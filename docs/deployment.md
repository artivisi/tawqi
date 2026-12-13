# Deployment Model

Decided 2026-11-26 for the first two deployments, Universitas Tazkia (under Kemenag) and STMIK Tazkia (under Kemdiktisaintek): **one Tawqi installation per institution**, on shared infrastructure. Tawqi is not multi-tenant.

## Why not multi-tenant

- Each institution signs as a separate legal body, under its own SK and its own verification domain, and its certificates name it as the organisation. Separate installations make it impossible for a filtering bug to let one institution's official sign as the other, or expose the other's documents.
- Auditors (BAN-PT/LAM for one, Kemenag for the other) ask for one institution's audit log and documents. A separate database answers that directly.
- Multi-tenancy would need a tenant column on every table, tenant resolution from the request host, a CA, verify URL, branding and admin roles per tenant, and cross-tenant leak tests. That cost pays off with many institutions, not two.

Revisit if Tawqi is offered as a hosted service to many campuses. Keeping institution identity in configuration (below) keeps that path open.

## Shared and per-institution resources

| Layer | Shared | Per institution |
|---|---|---|
| Server, application artifact | Yes | Own process, own config file |
| PostgreSQL server | Yes | Own database and database user |
| OpenBao cluster | Yes | Own PKI issuing mount, Transit mount or key prefix, policy, AppRole |
| Certificate chain | One offline root CA (e.g. "Yayasan Tazkia Root CA") | Own issuing (intermediate) CA, subject O = institution name |
| File storage | — | Own storage path |
| Hostnames | — | `sign.<domain>` and `verify.<domain>` |
| Document code prefix | — | Own prefix |

A document that needs signatures from both institutions (e.g. a joint letter) is signed in one installation, then the same PDF is signed in the other. PAdES allows several signatures on one PDF.

An official who signs for both institutions gets an account and certificate in each installation, since they sign in a different capacity for each.

## Infrastructure

| Component | Notes |
|---|---|
| Tawqi application | One process per institution |
| PostgreSQL | One database per institution |
| OpenBao | One cluster for all installations; see "OpenBao in production" |
| Reverse proxy with TLS | Terminates `sign.*` and `verify.*`; rate-limits `verify.*` |
| SMTP | Activation invites, rejection and failure notices |
| NTP | `chrony` with 3–4 public sources (e.g. `id.pool.ntp.org`, `time.google.com`, `time.cloudflare.com`); outbound UDP 123; alert when offset exceeds 1 s |
| Backups | PostgreSQL dump, signed-PDF storage, and OpenBao Raft snapshot, taken together so they restore to a consistent point |
| Monitoring | OpenBao sealed, clock offset, webhook delivery failures, certificates nearing expiry |

Not used:

- **LDAP.** Signers are a few dozen officials per institution, appointed from an SK that names their institutional Google email (`docs/manual/01-admin.md`). A directory adds nothing to that evidence, does not hold position or term of office, and would let whoever controls a directory account control signatures. Local accounts with TOTP. OIDC login through a campus identity provider can be added later; the TOTP check on the sign action stays in Tawqi.
- **Kafka.** Client applications submit and download over REST and receive status by webhook, with polling as reconciliation (`docs/developer-guide/README.md`). A broker would only replace webhooks, at the cost of an extra dependency, an outbox, and a second delivery path. Not every integration needs messaging; revisit only if a concrete need appears that webhooks and polling cannot meet.
- **Timestamp authority (RFC 3161).** Signatures are PAdES-B-B, with signing time from the server clock. A TSA (PAdES-B-T) is needed only if signing time must be proven independently of Tawqi's own clock.

## OpenBao in production

- Integrated Raft storage; Raft snapshots in the backup set.
- Shamir unseal, threshold 3 of 5 shares. After any restart OpenBao is sealed and signing fails until it is unsealed; this is intended, and the sealed state raises an alert. `openbao-init.yml` stores the shares and the root token encrypted with Ansible Vault in the private deployment repository, and `openbao-unseal.yml` unseals with them; whoever holds that repository's password can unseal. An institution that wants the shares split between named holders distributes them from that file and removes them from the repository.
- **Offline root CA.** The root CA is generated outside the production OpenBao and signs each institution's intermediate; only the intermediates are imported into the production OpenBao. Two variants: `docker/openbao/root-ca-openssl.sh` (openssl on the operator's machine; used for Tazkia, root files kept encrypted with Ansible Vault in the deployment repository) and `docker/openbao/root-ca.sh` (an offline OpenBao).

## Hostnames

Each installation answers on two hostnames:

| Hostname | Users | Serves | Exposure |
|---|---|---|---|
| `verify.<institution-domain>` | Anyone holding a printed or PDF document | Public verification page and CRL only, read-only, no login | Internet, rate-limited |
| `sign.<institution-domain>` | Officials, document creators, admins, client applications (API) | Login, onboarding, signing portal, admin, REST API | Campus network or VPN where possible |

Example: `verify.stmik.tazkia.ac.id` / `sign.stmik.tazkia.ac.id`, and `verify.tazkia.ac.id` / `sign.tazkia.ac.id`.

- The verify hostname is printed in every QR code and must stay valid for as long as the documents do. It describes the function, not the product. Do not use `tawqi.*` for it: replacing the software later would leave old QR codes pointing at a product name. Avoid `verisign`: it is a registered trademark of an unrelated company.
- The sign hostname is not printed anywhere and can change later. `sign.*` is preferred for the same product-neutral reason.
- Session cookies are scoped to the sign hostname, so the public page never carries a staff session.

Product requirement: the application routes by `Host`. On the verify hostname, only the public verification paths and the CRL respond; every other path returns 404. On the sign hostname, everything except the public page responds. A request with any other `Host` is rejected and logged.

## Configuration

Every installation-specific value is required. The application refuses to start, naming the missing property, when any is absent. No default values: a second installation with a missing setting must fail at startup, not sign with the first installation's OpenBao mounts or print the wrong verify URL.

| Property | Example (STMIK) |
|---|---|
| `tawqi.institution.name` (O= in certificates) | `STMIK Tazkia` |
| `tawqi.institution.code` | `stmik` |
| `tawqi.institution.time-zone` (times shown on pages; storage is UTC) | `Asia/Jakarta` |
| `tawqi.hosts.sign` | `sign.stmik.tazkia.ac.id` |
| `tawqi.hosts.verify` | `verify.stmik.tazkia.ac.id` |
| `tawqi.hosts.verify-base-url` (QR prefix, must be on the verify host) | `https://verify.stmik.tazkia.ac.id/d/` |
| `tawqi.hosts.sign-base-url` (portal links in emails, must be on the sign host) | `https://sign.stmik.tazkia.ac.id/` |
| `tawqi.signing.document-code-prefix` | `STMIK` |
| `tawqi.openbao.pki-mount` | `pki-stmik` |
| `tawqi.openbao.transit-mount`, `transit-key-prefix` | `transit-stmik`, `signer-` |
| `tawqi.openbao.webhook-secret-key`, `totp-secret-key` | `webhook-secrets`, `totp-secrets` |
| `tawqi.portal.allowed-email-domains` (portal login: email domain, and the `tawqi.portal.sso.domain-claim` value unless `none`; exact match) | `tazkia.ac.id,stmik.tazkia.ac.id,nplecturer.tazkia.ac.id` |
| `tawqi.portal.totp-issuer` (title of the entry in the official's authenticator app; name the function, not the product) | `Tanda Tangan STMIK Tazkia` |
| Portal login provider (OIDC): `TAWQI_SSO_NAME` (shown to officials), `TAWQI_SSO_ISSUER_URI`, `TAWQI_SSO_DOMAIN_CLAIM` (`hd` for Google: only Workspace-managed accounts; `none` for a provider that issues institution accounts only), `TAWQI_SSO_CLIENT_ID`, `TAWQI_SSO_CLIENT_SECRET`; redirect URI `https://<sign-host>/login/oauth2/code/sso`. Google: OAuth client type Web application, user type Internal, issuer `https://accounts.google.com` | client `tawqi-stmik` in project `tawqi` |
| SMTP relay (`SMTP_HOST`, `SMTP_PORT`; STARTTLS required, no SMTP login) and sender `tawqi.mail.from` | `smtp-relay.gmail.com`, `587`, `noreply@tazkia.ac.id` |
| `tawqi.mail.security-notice-recipients` (copy of every activation and authenticator enrollment; IT and SDM, outside the control of a single mailbox) | IT and SDM addresses (not yet set) |
| `tawqi.branding.primary-color` (header bands, buttons, links; white text on it needs 4.5:1) | `#194189` |
| `tawqi.branding.accent-color` (current menu item; lightened on the darkened header it needs 4.5:1) | `#EE7B1D` |
| `tawqi.branding.logo` (`.svg` or `.png`, shown on a white tile in the header) | `/opt/tawqi-stmik/logo.svg` |
| `tawqi.storage.path` | `/var/lib/tawqi/stmik` |
| Database URL and credentials | `tawqi_stmik` |
| OpenBao AppRole | `tawqi-stmik` |
| `server.port`, `management.server.port` (`TAWQI_SERVER_PORT`, `TAWQI_MANAGEMENT_PORT`) | distinct per installation on one host; management binds to 127.0.0.1 and serves `/actuator/health` (OpenBao sealed = DOWN) |

`application-prod.yml` reads each from an environment variable (`TAWQI_INSTITUTION_NAME`, `TAWQI_SIGN_HOST`, …) with no fallback. `tawqi.webhook.*`, `tawqi.portal.totp-max-failures`, `totp-lockout-minutes` and `tawqi.mail.poll-seconds`, `retry-count`, `retry-delay-seconds` are the same for every installation and are set in `application.yml`.

### Portal login

Officials sign in to the portal with Google (OIDC). Spring Security validates the ID token (signature, issuer, audience, expiry, nonce). Tawqi then admits the login only when all of these hold:

- `email_verified` is true.
- `hd` is present and listed in `tawqi.portal.allowed-email-domains`, and so is the email's domain. Listing every domain (primary and secondary) covers both readings of `hd` for a secondary-domain user.
- The email belongs to a registered portal account with at least one position. A login never creates an account.

The first login binds the account to the Google `sub`; later logins are matched by `sub`, and a different `sub` with the same email is refused. Signing additionally needs a TOTP code per action. In one Workspace organisation an Internal OAuth client already limits Google's side to that organisation; the checks above still apply, because two installations (for example STMIK and Univ) share the organisation and each admits only its own registered officials.

### Email

Activation invitations and "waiting for your signature" notices go through an outbox table, written in the transaction that causes them and sent by a poller with retries. A failed send never blocks a submission or a signature; after the last retry the message stays `FAILED` and is logged at ERROR. With the Google Workspace SMTP relay, the relay rule admits the server's IP and senders in the institution's domain.

## OpenBao bootstrap

Scripts in `docker/openbao/`:

1. Once per cluster, on the **offline** OpenBao: `root-ca.sh init "<root CN>"`. The root key never enters the production cluster.
2. Per institution, on the production cluster: `institution.sh csr <code> "<name>" <file.csr>`.
3. On the offline OpenBao: `root-ca.sh sign <file.csr> <file.pem>`.
4. On the production cluster: `institution.sh import <code> "<name>" <file.pem> <verify-host>`. Creates the issuing CA `pki-<code>` (O = institution name, CRL distribution point `https://<verify-host>/crl`), the `signer-cert` role, Transit mount `transit-<code>` with keys `webhook-secrets` and `totp-secrets`, policy `tawqi-<code>` limited to those two mounts, and AppRole `tawqi-<code>`.

After an upgrade that adds keys or policy paths, `institution.sh update <code>` creates missing keys and rewrites the policy of an existing institution (`deploy/ansible/openbao-update.yml`).

With the openssl root, `deploy/ansible/institution.yml` runs steps 2 to 4 and writes the installation's secrets file.

Signer certificates are issued through `sign-verbatim`: Tawqi builds the CSR with the subject from `docs/signer-types.md` (CN, title, OU, O) and the Transit key's public key; the role fixes TTL and key usage (digitalSignature, nonRepudiation). The request sets `exclude_cn_from_sans`: the CN is a person or unit name, not a DNS name.

`dev-init.sh <code> "<name>" <verify-host>` runs all four steps against one OpenBao, for development and the test suite only. The tests authenticate with the resulting AppRole and check that it cannot use another institution's mounts.

## Provisioning

Ansible roles and playbooks: `deploy/ansible/` (hardening, PostgreSQL 17, OpenBao, Tawqi per installation, nginx, backup; run order in its README). Per-client inventory and secrets live in the private `tawqi-deploy` repository. `site.yml` refuses hosts without memory for one installation, and `instance.yml` refuses an installation that does not fit beside the existing ones (`deploy/ansible/vars/layout.yml`).

## Onboarding

Signer and institutional-key onboarding procedures live in the user manual draft, `docs/manual/01-admin.md`, and run on the admin pages (`sign.<host>/admin`).

The first admin of an installation is granted by a provision file with an `admins` list (`provision.yml`); the email must be on `tawqi.portal.allowed-email-domains`, and an account is created when the person holds no position. Further admins are granted on the admin pages. A `position-grants` list adds document types and client access to positions that already exist; it only adds (an item already granted is reported as unchanged), and an unknown position, type or client refuses the whole run. It works with `signer-management: external`, because that setting guards only the holder changes on the admin pages. An admin logs in with Google like an official; the role is checked on every admin request, and the last admin cannot be removed.
