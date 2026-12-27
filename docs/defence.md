# Practise independently

Use two normal and private browser sessions and an empty local database. Use no AI during the formal assessment.

1. Trace **List a book** from the submit handler through the security filter, validation, principal and parameterized insert. Explain why a submitted seller name cannot change ownership.
2. Draw the four possible paths from a pending request. Include what happens when another request wins. Predict HTTP results for missing CSRF, a duplicate offer and an approval from the reader. Verify them in the integration tests.
3. Run [these SQL queries](queries.sql) in a disposable database before and after a handoff. Move the status predicate from ON to WHERE. Explain which books disappear and why count(*) changes the zero case.
4. Add a condition filter to the REST endpoint. Combine it with subject and a mixed-case title in a new test. Verify the existing unfiltered endpoint still works. Wire the control into the client.
5. Explain what happens if two owners' browser tabs accept different requests simultaneously. Locate the transaction boundary, row lock and stale-state check. Run the race test with `./mvnw -Dtest=ExchangeTest#exactlyOneApprovalWins test`.
6. Restart the server. Check that the session expires and that listings survive. Explain why a free web instance needs an external database.

Before submitting, verify the live links from a signed-out window, confirm the individual arrangement with the lecturer and check the database lifetime against the expected grading date.
