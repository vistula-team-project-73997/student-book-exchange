-- Demand per listing, including books with no pending requests
SELECT b.id, b.title, b.seller, count(r.id) AS pending
FROM books b LEFT JOIN requests r ON r.book_id=b.id AND r.status='Pending'
GROUP BY b.id,b.title,b.seller ORDER BY pending DESC, b.id;

-- An empty result means every reservation has exactly one accepted request
-- and all other books have none.
SELECT b.id, b.state, count(r.id) AS accepted
FROM books b LEFT JOIN requests r ON r.book_id=b.id AND r.status='Accepted'
GROUP BY b.id,b.state
HAVING count(r.id) <> CASE WHEN b.state='Reserved' THEN 1 ELSE 0 END;

-- Compare the plan before and after loading a large synthetic dataset.
EXPLAIN SELECT id FROM requests WHERE book_id=1 AND status='Pending';
