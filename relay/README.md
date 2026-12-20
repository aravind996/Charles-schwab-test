# Relay • controlled link policy delivery

Version 2 is a local Java 21 interview prototype. Start in a clean directory. Earlier workflow folders have no integrity metadata and are incompatible. The Spring service already exists. The agent builds a new link policy and can evolve it through approved changes. It cannot generate an entire Spring project or edit arbitrary repositories.

## Start

Use a full JDK 21 and Maven 3.9+. Run from the directory containing pom.xml. First build requires Maven Central access.

    mvn test
    mvn spring-boot:run

Open http://127.0.0.1:8080. Keep the server on loopback. No API key or external infrastructure is needed. For a quick CLI demonstration with automated approvals in a temporary directory, use only the JDK.

    java src/main/java/demo/Flow.java

To enable optional Spring AI review, set OPENAI_API_KEY before startup. This sends the requirement to OpenAI. Use only synthetic requests approved for external processing. The reviewer suggests tests and risks and can request clarification. Exceptions fall back to local planning. Only a human can approve a design or release. The model has no shell, credentials in its prompt, or file tools.

## Interview walkthrough

1. Start with a fresh data directory. Select Greenfield, Create plan, then Approve & test. Inspect LinkRules.java, Check.java and history. Release policy. Shorten https://example.org, open the link and refresh clicks. Expect 302 and one click.
2. Choose Brownfield and create the seven-day plan. Compare previous and proposed code. Verify new links still have no expiry before release. Release and shorten again. Expect seven days. Roll back and check that subsequent links revert to no expiry. Stored deadlines stay unchanged.
3. Choose Ambiguous, create a plan and show the CLARIFY gate. Replace the text with “Expire new links after 30 days” and select Revise this run. Inspect the parent ID. Approve, inspect validation and reject at review to demonstrate safe stop.
4. Select Restrict host. Create a plan and approve it. Inspect the HOST change in the diff and release it. Verify https://example.org succeeds and https://example.net fails. Roll back.
5. Visit /metrics for aggregate outcomes. Inspect data/runs/<uuid>/history for timestamped steps. CLI timings include automated approvals and do not represent production performance.

## Components and decisions

React 18 is served locally from WebJars. Api delegates workflow operations to Flow. Each UUID has a file-backed specification, baseline, state, generated sources, documentation and journal. A local active pointer selects the approved lifetime. The application compiles the approved source from validated parameters on first use, runs its checks and loads the resulting class. Creation uses its code generator, exact host check and deadline. Redirects use its expiry predicate. Existing stored links retain their original destinations and deadlines.

The planner understands the shortener preset and integer days from 1 to 365 and the phrase “only example.org” for an exact destination host. Check its interpretation before approval, especially for mixed requirements. Revisions supersede the old plan and recompute the graph. A changed baseline invalidates the proposal and automatically creates a fresh plan for another review. The graph inspects the previous module and its public methods, updates its constants and records the source diff, then test, policy check and documentation on virtual threads. Review requires all three to pass. Compilation uses the JDK compiler with annotation processing disabled. The generated check exercises deadline calculation and both sides of the expiry boundary. An I/O failure gets one retry. Validation failures stop the run. A review rejection leaves the active pointer unchanged.

POST /runs accepts {"spec":"Expire in 7 days"} with optional parent UUID. GET /runs/{id} returns evidence. POST /runs/{id}/{action} accepts {} for approve, reject, release or rollback. Use application/json for all POSTs. POST /links accepts {"url":"https://example.org"} and returns code, path and days. GET /r/{code} redirects or returns 404/410. GET /links/{code}/stats returns clicks. GET /actuator/health reports health.

## Optional event profile

With Docker Compose installed, start dependencies and wait for Kafka, Redis and PostgreSQL to be ready before starting the app.

    docker compose up -d
    mvn spring-boot:run -Dspring-boot.run.profiles=events

Stop the application and run docker compose down when finished. Credentials in compose.yaml are local examples. The events profile uses a different link database but shares the policy directory. Redis is a five-minute read-through cache with SQL fallback. Redirects persist a pending event before returning. A scheduled publisher deletes it only after Kafka acknowledgement. Redelivery is possible. PostgreSQL deduplicates by event ID. Click totals are eventually consistent. Stop Kafka, follow a link, restart Kafka and verify pending drains and one click is counted. This integration path needs a Docker environment for verification.

## Secure local demonstration

Without keys the application is a single-user loopback demo. For role enforcement, set RELAY_ENGINEER and RELAY_REVIEWER to different random strings of at least 24 characters. Set RELAY_AUDIT_KEY to a separate persistent random secret before creating any runs. Keep this key unchanged between restarts. In PowerShell, the following creates disposable values for a clean demonstration.

    $env:RELAY_ENGINEER = [guid]::NewGuid().ToString("N")
    $env:RELAY_REVIEWER = [guid]::NewGuid().ToString("N")
    $env:RELAY_AUDIT_KEY = [guid]::NewGuid().ToString("N")
    mvn spring-boot:run

In Access & reliability, enter the engineer key to create or revise a plan. Switch to the reviewer key to approve, reject, release or roll back. Both roles can read results and create links. Keys stay in React state. API clients send Authorization with the Bearer scheme. Redirects are public. The interceptor limits POST traffic globally to 120 requests per minute. Exceeding the budget returns 429.

Use python acceptance.py from a second process with the same role environment variables against a disposable secured instance. It creates a three-day policy restricted to example.org, verifies denials, exercises a real redirect without contacting the destination, checks analytics and rolls back. For the unkeyed UI smoke test install Python Playwright and Chromium, then run python smoke.py against a fresh default instance.

## Architecture and release controls

See ARCHITECTURE.md for the graph, risks and incident procedure. The optional event profile retries a failed consumer twice before forwarding to url.clicked.DLT. Investigate schema, connectivity and event IDs before replay. Use the original event ID to preserve deduplication. GitHub Actions includes a Docker-based acceptance job. It requires the project contents at repository root.

## Evidence and limitations

The local verification covered 11 passing Maven tests, a Chromium dashboard walkthrough, a JDK-only run and a secured HTTP walkthrough using H2. Docker services and the live OpenAI path have not been verified here. No production throughput or availability claims are made. Generated code is constrained to the link domain. The system cannot implement arbitrary repository changes. The underlying REST adapter, analytics infrastructure and SQL schema are supplied. Spring AI provides an optional risk review and clarification gate. Local code performs task scheduling, editing and validation.
