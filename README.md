# Tawqi (توقيع)

Self-hosted digital document signing platform with PKI-based certificate management. Targets institutions (campuses, government offices, enterprises) that need in-house signing infrastructure without per-signature commercial costs.

## Architecture

Single Spring Boot application serving three logical components:

- **Tawqi Service** — REST API for signing operations
- **Tawqi Portal** — Server-rendered web UI (Thymeleaf + HTMX)
- **Tawqi Verify** — Public signature verification page

External dependency: **HashiCorp Vault OSS** for PKI engine, Transit signing, and secrets management.

```mermaid
graph LR
    A["Campus Apps<br/>(SMILE, Finance,<br/>HRIS, etc.)"] -- "REST API" --> B
    B -- "Webhook" --> A
    B["Tawqi (Spring Boot)<br/>Service | Portal | Verify"] -- "Vault API" --> C["HashiCorp Vault<br/>PKI + Transit<br/>KV + Database"]
    B --> D["PostgreSQL 17<br/>+ File Storage"]
```

## Tech Stack

| Layer | Technology |
|---|---|
| Language | Java 25 (virtual threads) |
| Framework | Spring Boot 4.x (WebMVC) |
| PDF Signing | Apache PDFBox 3.x (PKCS#7/CMS, PAdES-B-B) |
| CMS/Crypto | Bouncy Castle |
| QR Code | ZXing |
| Template Engine | Thymeleaf + HTMX 2.x + Alpine.js |
| Database | PostgreSQL 17 |
| Migrations | Flyway |
| Vault Client | Spring Cloud Vault |
| Build | Maven |
| Testing | JUnit 5 + Testcontainers (real PG + Vault) |

## Prerequisites

- Java 25 (Eclipse Temurin recommended)
- Docker and Docker Compose
- Maven 3.9+ (wrapper included)

## Quick Start

```bash
# Start PostgreSQL + Vault
docker compose -f docker/docker-compose.yml up -d

# Initialize Vault PKI (first time only)
docker compose -f docker/docker-compose.yml exec vault sh /vault/config/init-pki.sh

# Run the application
./mvnw spring-boot:run -Dspring-boot.run.profiles=dev

# Run tests
./mvnw test
```

## PDF Signing Flow

1. Document submitted via API → stored as `PENDING`
2. Signer assigned (single or sequential workflow)
3. Service retrieves Transit signing key from Vault
4. PDFBox embeds PKCS#7 detached signature into PDF
5. QR code generated and embedded as visible annotation
6. Signed PDF stored → status becomes `SIGNED`
7. Verification via QR scan or PDF upload extracts and validates CMS signature

Key design: private keys never leave Vault. The service sends a SHA-256 hash to Vault Transit, which returns the raw signature. The certificate is issued via Vault PKI using a CSR built from the Transit key's public key, ensuring the certificate and signing key are aligned.

## Legal Standing

Tawqi signatures are uncertified electronic signatures under Indonesian law (UU ITE, PP 71/2019): legally valid, suited to internal and institutional documents, not to contracts or documents that require a PSrE-certified signature. See [docs/legal-and-usage.md](docs/legal-and-usage.md) for the Article 11 mapping, document suitability, and the product requirements that follow.

| Document | Audience |
|---|---|
| [docs/signer-types.md](docs/signer-types.md) | Everyone: personal vs institutional signers, basis, consent, data model |
| [docs/deployment.md](docs/deployment.md) | Operators: one installation per institution, hostnames, required configuration, Vault layout |
| [docs/developer-guide/](docs/developer-guide/README.md) | Developers of client applications (SPMB, SMILE/SILINCAH, kiosk): API contract and per-application integration |
| [docs/manual/](docs/manual/README.md) | Admins, signing officials, document recipients (Indonesian, draft) |

## Project Structure

```
src/main/java/id/artivisi/tawqi/
├── TawqiApplication.java
├── config/          # TawqiProperties, VaultConfig, SecurityConfig, WebMvcConfig
├── domain/          # JPA entities, enums, base class
├── repository/      # Spring Data JPA repositories
├── service/         # Core services (signing, verification, Vault PKI, QR)
├── api/             # REST controllers (planned)
└── web/             # Thymeleaf controllers (planned)
```

## Configuration

See `src/main/resources/application.yml` for all `tawqi.*` properties. Key settings:

```yaml
tawqi:
  storage:
    path: /var/lib/tawqi/documents
  vault:
    pki-mount: pki-campus
    transit-mount: transit
    transit-key-prefix: signer-
  signing:
    qr-base-url: https://verify.example.ac.id/doc/
    document-id-prefix: TQ
```

## Testing

All tests run against real PostgreSQL and Vault via Testcontainers. No mocks.

```bash
./mvnw test
```

## License

Apache-2.0
