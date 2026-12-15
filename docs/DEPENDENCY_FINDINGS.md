# API dependency findings

A Trivy scan of the original Spring Boot 3.5.16 JAR on December 14, 2026 reported 16 high and critical matches. All 16 are resolved in the current build. No finding is suppressed or ignored. See the [audit report](../FINAL_AUDIT_REPORT.md) for the latest JAR and image scan results.

## Resolution

Fourteen matches had patches within their release lines. The two Spring MVC matches did not: Spring lists the 6.2 fix (6.2.20) as enterprise-only, and 7.0.9 as the first fixed open-source release. Overriding `spring-webmvc` alone across a major version is unsupported, so the whole stack moved to Spring Boot 4.1.3.

| Family | Before | Now | Managed by |
| --- | --- | --- | --- |
| Spring MVC | 6.2.19 | 7.0.11 | Spring Boot 4.1.3 |
| Embedded Tomcat | 10.1.55 | 11.0.27 | Spring Boot 4.1.3 |
| Jackson | 2.21.4 | Jackson 3 (`tools.jackson`) | Spring Boot 4.1.3 |
| Netty | 4.1.135.Final | 4.2.20.Final | Spring Boot 4.1.3 |
| PostgreSQL JDBC | 42.7.11 | 42.7.15 | `postgresql.version` property |

A control scan of the old JAR still reports the two Spring MVC advisories, which shows the scanner detects them and the clean result is not a database gap.

## Original findings

| Package | Installed | Advisory | Severity | Reported fixes |
| --- | --- | --- | --- | --- |
| com.fasterxml.jackson.core:jackson-core | 2.21.4 | CVE-2026-89407 | HIGH | 2.18.11, 2.21.7, 2.22.3 |
| com.fasterxml.jackson.core:jackson-core | 2.21.4 | CVE-2026-89425 | HIGH | 2.21.7, 2.22.3, 2.18.11 |
| com.fasterxml.jackson.core:jackson-databind | 2.21.4 | CVE-2026-68497 | HIGH | 2.18.10, 2.21.6, 2.22.2 |
| com.fasterxml.jackson.core:jackson-databind | 2.21.4 | CVE-2026-91776 | HIGH | 2.18.11, 2.21.7, 2.22.3 |
| com.fasterxml.jackson.core:jackson-databind | 2.21.4 | CVE-2026-91777 | HIGH | 2.21.7, 2.18.11, 2.22.3 |
| io.netty:netty-codec | 4.1.135.Final | CVE-2026-59901 | HIGH | 4.1.136.Final |
| io.netty:netty-handler | 4.1.135.Final | CVE-2026-75595 | CRITICAL | 4.2.17.Final, 4.1.137.Final |
| org.apache.tomcat.embed:tomcat-embed-core | 10.1.55 | CVE-2026-55276 | CRITICAL | 11.0.23, 10.1.56, 9.0.119 |
| org.apache.tomcat.embed:tomcat-embed-core | 10.1.55 | CVE-2026-65182 | CRITICAL | 11.0.25, 10.1.58, 9.0.121 |
| org.apache.tomcat.embed:tomcat-embed-core | 10.1.55 | CVE-2026-65637 | CRITICAL | 11.0.25, 10.1.59, 9.0.121 |
| org.apache.tomcat.embed:tomcat-embed-core | 10.1.55 | CVE-2026-65905 | CRITICAL | 11.0.25, 10.1.58, 9.0.121 |
| org.apache.tomcat.embed:tomcat-embed-core | 10.1.55 | CVE-2026-68525 | CRITICAL | 11.0.25, 10.1.58, 9.0.121 |
| org.apache.tomcat.embed:tomcat-embed-core | 10.1.55 | CVE-2026-53404 | HIGH | 11.0.23, 10.1.56, 9.0.119 |
| org.postgresql:postgresql | 42.7.11 | CVE-2026-54291 | HIGH | 42.7.12 |
| org.springframework:spring-webmvc | 6.2.19 | CVE-2026-47884 | CRITICAL | 7.0.9 |
| org.springframework:spring-webmvc | 6.2.19 | CVE-2026-47890 | CRITICAL | 7.0.9 |

Reported fixes come from the scanner's snapshot and may span incompatible release lines.

## Container images

The first scans of the five runtime images also reported high and critical matches in operating system packages and bundled binaries. The API and web images now apply Alpine updates at build time, the web image uses the official Nginx base, Mailpit is updated, and PostgreSQL and Redis are built from small local Dockerfiles in `docker/`. The PostgreSQL image replaces the bundled `gosu` binary with `su-exec`.

New advisories appear continually. Rebuild with `--pull --no-cache` and rescan before any release.
