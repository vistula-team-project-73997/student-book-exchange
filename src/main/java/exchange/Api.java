package exchange;

import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.web.csrf.CsrfToken;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

import java.security.Principal;
import java.util.*;
import static org.springframework.http.HttpStatus.*;

@RestController
@RequestMapping("/api")
public class Api {
    private final JdbcTemplate db;
    private final BCryptPasswordEncoder passwords;

    Api(JdbcTemplate db, BCryptPasswordEncoder passwords) {
        this.db = db;
        this.passwords = passwords;
    }

    @GetMapping("/health")
    Map<String,Integer> health() { return Map.of("database", db.queryForObject("SELECT 1", Integer.class)); }

    @GetMapping("/session")
    Map<String,String> session(Principal p, CsrfToken token) {
        return Map.of("handle", p == null ? "" : p.getName(), "csrf", token.getToken());
    }

    record Account(@NotNull @Pattern(regexp="[a-zA-Z0-9_]{3,24}") String username,
                   @NotBlank @Size(min=10,max=64) String password) {}

    @PostMapping("/register") @ResponseStatus(CREATED)
    void register(@Valid @RequestBody Account account) {
        if (account.password.getBytes(java.nio.charset.StandardCharsets.UTF_8).length > 72)
            throw new ResponseStatusException(BAD_REQUEST,"Password exceeds 72 UTF-8 bytes.");
        try {
            db.update("INSERT INTO members(handle,password_hash) VALUES (?,?)",
                account.username.toLowerCase(Locale.ROOT), passwords.encode(account.password));
        } catch (DuplicateKeyException e) {
            throw new ResponseStatusException(CONFLICT,"That username is taken.");
        }
    }

    record Book(@NotBlank @Size(max=100) String title, @NotBlank @Size(max=80) String author,
                @NotNull @Pattern(regexp="Computing|Business|Science|Arts|Languages|Other") String subject,
                @NotNull @Pattern(regexp="Like new|Good|Fair") String quality,
                @NotNull @Size(max=400) String details) {}

    @GetMapping("/books")
    List<Map<String,Object>> books(@RequestParam(defaultValue="") String q,
                                    @RequestParam(defaultValue="") String subject,
                                    @RequestParam(defaultValue="") String quality) {
        if (!Set.of("", "Like new", "Good", "Fair").contains(quality))
            throw new ResponseStatusException(BAD_REQUEST, "Choose Like new, Good or Fair.");
        return db.queryForList("""
            SELECT * FROM books WHERE state='Available'
            AND (position(lower(?) in lower(title))>0 OR position(lower(?) in lower(author))>0)
            AND (?='' OR subject=?)
            AND (?='' OR quality=?)
            ORDER BY id DESC
            """, q.strip(),q.strip(),subject,subject,quality,quality);
    }

    @GetMapping("/desk")
    Map<String,Object> desk(Principal p) {
        String user = p.getName();
        return Map.of("books", db.queryForList("""
            SELECT b.*, count(r.id) AS pending FROM books b
            LEFT JOIN requests r ON b.id=r.book_id AND r.status='Pending'
            WHERE b.seller=? GROUP BY b.id ORDER BY b.id DESC
            """, user), "requests", db.queryForList("""
            SELECT r.*, b.title,b.seller FROM requests r JOIN books b ON b.id=r.book_id
            WHERE r.reader=? OR b.seller=? ORDER BY r.id DESC
            """,user,user));
    }

    @PostMapping("/books") @ResponseStatus(CREATED)
    void create(Principal p,@Valid @RequestBody Book b) {
        db.update("INSERT INTO books(seller,title,author,subject,quality,details) VALUES(?,?,?,?,?,?)",
            p.getName(),b.title.strip(),b.author.strip(),b.subject,b.quality,b.details.strip());
    }

    // All operations on a copy lock its parent row first, including request creation.
    private Map<String,Object> lock(long id) {
        return db.queryForList("SELECT * FROM books WHERE id=? FOR UPDATE",id)
            .stream().findFirst().orElseThrow(() -> new ResponseStatusException(NOT_FOUND,"Listing removed."));
    }

    private void require(boolean allowed) {
        if (!allowed) throw new ResponseStatusException(FORBIDDEN,"You cannot perform this action.");
    }

    private void check(boolean valid) {
        if (!valid) throw new ResponseStatusException(CONFLICT,"This item has changed. Refresh your desk.");
    }

    private void editable(Principal p,long id) {
        var b = lock(id);
        require(p.getName().equals(b.get("seller")));
        check("Available".equals(b.get("state")));
        if (db.queryForObject("SELECT count(*) FROM requests WHERE book_id=? AND status='Pending'",Long.class,id)>0)
            throw new ResponseStatusException(CONFLICT,"Resolve pending requests first.");
    }

    @PutMapping("/books/{id}") @Transactional
    public void edit(Principal p,@PathVariable long id,@Valid @RequestBody Book b) {
        editable(p,id);
        db.update("UPDATE books SET title=?,author=?,subject=?,quality=?,details=? WHERE id=?",
            b.title.strip(),b.author.strip(),b.subject,b.quality,b.details.strip(),id);
    }

    @DeleteMapping("/books/{id}") @Transactional
    public void delete(Principal p,@PathVariable long id) {
        editable(p,id);
        db.update("DELETE FROM books WHERE id=?",id);
    }

    record Proposal(@NotBlank @Size(max=300) String message) {}

    @PostMapping("/books/{id}/requests") @Transactional @ResponseStatus(CREATED)
    public void request(Principal p,@PathVariable long id,@Valid @RequestBody Proposal proposal) {
        var b = lock(id);
        require(!p.getName().equals(b.get("seller")));
        check("Available".equals(b.get("state")));
        if (db.queryForObject("SELECT count(*) FROM requests WHERE book_id=? AND reader=? AND status='Pending'",
                Long.class,id,p.getName())>0)
            throw new ResponseStatusException(CONFLICT,"You already requested this book.");
        db.update("INSERT INTO requests(book_id,reader,message) VALUES(?,?,?)",id,p.getName(),proposal.message.strip());
    }

    record Decision(@NotNull String action, @Size(max=200) String pickup) {}

    @PatchMapping("/requests/{id}") @Transactional
    public void decide(Principal p,@PathVariable long id,@Valid @RequestBody Decision d) {
        long book = db.queryForList("SELECT book_id FROM requests WHERE id=?",Long.class,id)
            .stream().findFirst().orElseThrow(() -> new ResponseStatusException(NOT_FOUND,"Request missing."));
        var b = lock(book);
        var r = db.queryForMap("SELECT * FROM requests WHERE id=?",id);
        boolean owner = p.getName().equals(b.get("seller"));
        boolean reader = p.getName().equals(r.get("reader"));
        boolean pending = "Pending".equals(r.get("status"));
        boolean accepted = "Accepted".equals(r.get("status"));
        String pickup = "";
        String status;
        switch (d.action) {
            case "accept" -> {
                require(owner);
                check(pending && "Available".equals(b.get("state")));
                if (d.pickup == null || d.pickup.isBlank())
                    throw new ResponseStatusException(BAD_REQUEST,"Provide a public meeting place and time.");
                pickup = d.pickup.strip();
                db.update("UPDATE books SET state='Reserved' WHERE id=?",book);
                db.update("UPDATE requests SET status='Declined' WHERE book_id=? AND id<>? AND status='Pending'",book,id);
                status = "Accepted";
            }
            case "decline" -> { require(owner); check(pending); status = "Declined"; }
            case "cancel" -> {
                require(reader || owner);
                check((pending && reader) || accepted);
                if (accepted) db.update("UPDATE books SET state='Available' WHERE id=?",book);
                status = "Cancelled";
            }
            case "complete" -> {
                require(owner);
                check(accepted);
                db.update("UPDATE books SET state='Exchanged' WHERE id=?",book);
                status = "Completed";
            }
            default -> throw new ResponseStatusException(BAD_REQUEST,"Unknown action.");
        }
        db.update("UPDATE requests SET status=?,pickup=? WHERE id=?",status,pickup,id);
    }

    @ExceptionHandler(org.springframework.web.bind.MethodArgumentNotValidException.class)
    @ResponseStatus(BAD_REQUEST)
    Map<String,String> invalid() {
        return Map.of("error","Invalid or missing fields. Check length and required values.");
    }

    @ExceptionHandler(ResponseStatusException.class)
    org.springframework.http.ResponseEntity<?> problem(ResponseStatusException ex) {
        return org.springframework.http.ResponseEntity.status(ex.getStatusCode()).body(Map.of("error", ex.getReason()));
    }
}

