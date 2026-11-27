# WSO Intelligence

WSO Intelligence receives ServiceNow authorization events, investigates existing WSO access failures, and publishes evidence-backed recommendations for operators. The Angular console shows ticket state, investigation evidence, recommendations, and audit history. Investigation completion and access verification are separate statuses.

## Run the local demo

With Docker and Compose:

```sh
docker compose up --build
```

Open http://localhost:8090 and sign in with `operator` / `local-operator`. The container serves Angular and the API from one origin. Local storage persists in the Compose volume.

For Java 21 and Maven 3.9, run this from the repository root:

```sh
mvn -f backend/pom.xml spring-boot:run
```

In a second terminal, use Node 24 and run:

```sh
cd frontend
npm ci
npm start
```

Open http://localhost:4200. The Angular dev server proxies API calls to Spring Boot on port 8090. To package the UI and API in one JAR without Docker, build the frontend and run `mvn -f backend/pom.xml -Pwith-ui verify`.

| Local role | Username | Password |
| --- | --- | --- |
| Viewer | `viewer` | `local-viewer` |
| Operator | `operator` | `local-operator` |
| Approver | `approver` | `local-approver` |
| Admin | `admin` | `local-admin` |

The local profiles seed synthetic data. Set `WSO_SEED_DEMO=false` to start a fresh database without seeds. Set `WSO_APPROVALS_ENABLED=true` to exercise synthetic approvals. See the [setup guide](docs/setup-guide.md) for a webhook example and scenario details.

## Verify

```sh
mvn -f backend/pom.xml verify
cd frontend
npm ci
npm run build
npm test
npx playwright install chromium
npm run e2e
```

The browser suite expects the local demo to be running at port 4200 and approvals disabled. Set `WSO_E2E_URL` to use another origin or `WSO_CHROMIUM` to use a system Chromium.

## Project documentation

- [Architecture](docs/architecture.md)
- [API documentation](docs/api-documentation.md)
- [Local and cloud setup](docs/setup-guide.md)
- [Security model](docs/security.md)
- [Client decisions for live operation](docs/client-requirements.md)
- [Implementation plan](docs/implementation-plan.md)
