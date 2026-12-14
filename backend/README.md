# beefcare

This Spring Boot backend was originally generated with JHipster 9.1.0 and now serves the standalone Vite/React frontend in [`../frontend`](../frontend) (the legacy `src/main/webapp` bundle and `npmw` wrapper have been removed).

See [`../docs/LOCAL_SETUP.md`](../docs/LOCAL_SETUP.md) for full local environment setup (PostgreSQL, Mailpit, `.env`, and seed accounts) and [`../docs/testing/COMMANDS.md`](../docs/testing/COMMANDS.md) / [`AGENTS.md`](AGENTS.md) for testing guidelines.

## Project Structure

- `src/` — standard Spring Boot Java source and resources (`config/liquibase` for schema migrations)
- `src/main/docker/` — Docker Compose configurations for dependent services and containerized runs
- `mvnw`, `mvnw.cmd` — Maven Wrapper (`./mvnw` on macOS/Linux, `.\mvnw.cmd` on Windows)

## Development

Start PostgreSQL and Mailpit from the repository root:

```bash
docker compose -f compose.backend.yml up -d --wait
```

Run the backend from `backend/` using the Maven Wrapper:

```bash
./mvnw --batch-mode '-Pdev,!webapp' -Dspotless.skip=true -Djacoco.skip=true -Dspring-boot.run.profiles=dev,local spring-boot:run
```

On Windows (PowerShell):

```powershell
.\mvnw.cmd --batch-mode '-Pdev,!webapp' '-Dspotless.skip=true' '-Djacoco.skip=true' '-Dspring-boot.run.profiles=dev,local' spring-boot:run
```

To run the frontend client in a separate terminal from `../frontend`:

```bash
cd ../frontend
npm install
npm run dev
```

## Building for production

### Packaging as jar

To build the final jar for production, run:

```bash
./mvnw -Pprod clean verify
```

To run the packaged application:

```bash
java -jar target/*.jar
```

Then navigate to [http://localhost:8080](http://localhost:8080) (or check `/management/health`).

### Packaging as war

To package your application as a war in order to deploy it to an application server, run:

```bash
./mvnw -Pprod,war clean verify
```

### JHipster Control Center

JHipster Control Center can help you manage and control your application(s). You can start a local control center server (accessible on http://localhost:7419) with:

```bash
docker compose -f src/main/docker/jhipster-control-center.yml up
```

## Testing

### Spring Boot tests

To run unit and H2 service integration tests (Surefire):

```bash
./mvnw test -Djacoco.skip=true
```

To run full integration tests including `*IT*` suites (Failsafe, requires Docker for Testcontainers `postgres:16.15`):

```bash
./mvnw verify -Djacoco.skip=true
```

### Client tests

Frontend tests and typechecks run in `../frontend`:

```bash
cd ../frontend
npm test
npm run typecheck
```

## Others

### Code quality using Sonar

Sonar is used to analyse code quality. You can start a local Sonar server (accessible on http://localhost:9001) with:

```bash
docker compose -f src/main/docker/sonar.yml up -d
```

Note: we have turned off forced authentication redirect for UI in [src/main/docker/sonar.yml](src/main/docker/sonar.yml) for out of the box experience while trying out SonarQube, for real use cases turn it back on.

You can run a Sonar analysis with using the [sonar-scanner](https://docs.sonarqube.org/display/SCAN/Analyzing+with+SonarQube+Scanner) or by using the maven plugin.

Then, run a Sonar analysis:

```bash
./mvnw -Pprod clean verify sonar:sonar -Dsonar.login=admin -Dsonar.password=admin
```

If you need to re-run the Sonar phase, please be sure to specify at least the `initialize` phase since Sonar properties are loaded from the sonar-project.properties file.

```bash
./mvnw initialize sonar:sonar -Dsonar.login=admin -Dsonar.password=admin
```

Additionally, Instead of passing `sonar.password` and `sonar.login` as CLI arguments, these parameters can be configured from [sonar-project.properties](sonar-project.properties) as shown below:

```bash
sonar.login=admin
sonar.password=admin
```

For more information, refer to the [Code quality page](https://www.jhipster.tech/documentation-archive/v9.1.0/code-quality/).

### Docker Compose support

JHipster generates a number of Docker Compose configuration files in the [src/main/docker/](src/main/docker/) folder to launch required third party services.

For example, to start required services in Docker containers, run:

```bash
docker compose -f src/main/docker/services.yml up -d
```

To stop and remove the containers, run:

```bash
docker compose -f src/main/docker/services.yml down
```

[Spring Docker Compose Integration](https://docs.spring.io/spring-boot/reference/features/dev-services.html) is enabled by default. It's possible to disable it in `application.yml`:

```yaml
spring:
  ...
  docker:
    compose:
      enabled: false
```

You can also fully dockerize your application and all the services that it depends on.
To achieve this, first build a Docker image of your app with Jib by running:

```bash
./mvnw -Pprod clean verify jib:dockerBuild
```

Or build an arm64 Docker image when using an arm64 processor OS, i.e., Apple Silicon chips (M\*), running:

```bash
./mvnw -Pprod clean verify jib:dockerBuild -Djib-maven-plugin.architecture=arm64
```

Then run:

```bash
docker compose -f src/main/docker/app.yml up -d
```

For more information refer to [Docker and Docker-Compose](https://www.jhipster.tech/documentation-archive/v9.1.0/docker-compose/).

## References

- [BeefCare Local Setup Guide](../docs/LOCAL_SETUP.md)
- [BeefCare Testing Commands](../docs/testing/COMMANDS.md)
- [JHipster 9.1.0 archive](https://www.jhipster.tech/documentation-archive/v9.1.0)
- [Using Docker and Docker-Compose](https://www.jhipster.tech/documentation-archive/v9.1.0/docker-compose)
- [Code quality page](https://www.jhipster.tech/documentation-archive/v9.1.0/code-quality/)
