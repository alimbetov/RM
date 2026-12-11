# RM-GAZ-URL-FINAL-Q5 — hostname migration ingress qualification harness
Baseline 9724b4b0a891bfa905f695153b247274c2a51a35. Candidate implementation, full ingress execution NOT_RUN.
The operator can run the actual executable RM jar twice with isolated dev H2 and synthetic keys, loopback HTTP upstream and TLS nginx reverse proxy, two certificate SAN names, new external /rm prefix, hostile forwarded headers, no user sessions. Python read-only probe verifies canonical health headers, rendered OpenAPI servers, current/previous Native origin, secure host-only CSRF cookie and no redirects. TLS verification remains enabled using ephemeral test certificate; no production network or credential access. Both phases use the same jar but separate in-memory databases, so this is origin/ingress qualification, not persistent database migration or cross-host session reuse. Real deployment, PostgreSQL continuity, OIDC and binary lifecycle through actual ingress still require separate evidence.
Run from repository root on Linux with Java 21, nginx, openssl, curl and Python 3:
```bash
mvn -B -ntp -DskipTests package
bash scripts/qualification/run_rm_hostname_migration.sh target/rm-0.0.1-SNAPSHOT.jar
```
Probe unit tests and shell syntax validation registered in existing diagnostic CI, along with NativeOriginPolicyTest. Full TLS harness is manual until actual execution and CI capacity review. Registry blob synchronized atomically; no release gate or existing test removed. FAS OPEN, Exact-SHA pending.
