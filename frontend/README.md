# RM React Foundation — non-live smoke candidate
Same repository, Java backend remains at root. Node 22.12+ and npm, JDK 21, Maven 3.9+.
The first install resolves pinned direct dependencies and creates package-lock.json. Review and commit that lock before reproducible acceptance; it is intentionally not fabricated.
```bash
mvn clean package -Pfrontend
java -jar target/rm-0.0.1-SNAPSHOT.jar --spring.profiles.active=dev,frontend-smoke --server.address=127.0.0.1
```
Open http://localhost:8080/app/ (local example, not a compiled service URL).
```bash
cd frontend
npm test
npx playwright install chromium
RM_SMOKE_BASE_URL=http://localhost:8080 npm run smoke
```
For Vite hot reload: run backend separately, then `cd frontend && npm run dev` and open its printed URL. Only the existing public health GET is proxied. No arbitrary cross-origin credentials or native login. 
The optional Maven profile packages frontend/dist into BOOT-INF/classes/static/app. Default Maven build has no Node dependency. Smoke security admits static GET/HEAD only in explicit frontend-smoke profile, never prod/production or strict deployment. Existing API security remains unchanged; no CORS relaxation is required. Use only local disposable dev/H2 data. Native authentication requires canonical HTTPS, real origin/CSRF and separate R8 qualification. No live mutation, role assignment, tenant selection or actual CRM data. Preview IDs are not IAM roles. Health path is relative to /app/, preserving configured external prefix; no discovery headers are consumed as navigation to another origin. Reverse proxy prefix E2E remains open.
Playwright suite tests actual JAR served at local loopback and deliberately rejects anonymous business GET and unsafe static requests. Run only against local smoke instance. Browser success, dependency lock, Maven compilation and packaged JAR verification remain OPEN until actual execution.
