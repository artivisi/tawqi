# Tawqi Ansible deployment

Installs one or more Tawqi installations (one per institution, `docs/deployment.md`) on one Ubuntu host with shared PostgreSQL 17 and OpenBao. Installation-specific values live in a private client repository; these playbooks contain none and fail naming any required variable that is missing, empty or still `CHANGE_ME`.

## Playbooks

| Playbook | Scope | Does |
|---|---|---|
| `harden.yml` | host | `common` role only. No application component; runs on a small host. |
| `site.yml` | host | `common`, `postgresql`, `openbao`, `nginx` (base), `backup` (host timer). Refuses hosts below `site_min_vcpus` / the memory for one installation (`vars/layout.yml`) and hosts with active swap. |
| `openbao-init.yml` | host | Once per host: initialises OpenBao (5 shares, threshold 3), stores the output encrypted in the client repository, unseals, enables the audit log, creates the backup AppRole. |
| `openbao-unseal.yml` | host | Unseals OpenBao after a restart with the shares from the encrypted init file. |
| `institution.yml` | installation | Once per installation: PKI and Transit mounts, issuing CA signed by the root CA, policy and AppRole; writes the installation's encrypted secrets file. |
| `instance.yml` | installation | Database + role, system user, `/opt/tawqi-<code>`, `/var/lib/tawqi/<code>`, env file, systemd unit, nginx server blocks, backup registration. |
| `deploy.yml` | installation | Uploads `tawqi_jar_path`, restarts, waits for liveness, restores the previous jar if the new one does not become live, then reports readiness. |
| `setup-ssl.yml` | installation | One Let's Encrypt certificate `tawqi-<code>` for both hostnames (HTTP-01 webroot), then renders the TLS server blocks. |
| `backup.yml` | host | Runs `tawqi-backup.service` now. |
| `provision.yml` | installation | Loads one provision file (`ProvisionRunner`): document types, an API client, positions (code, title, document types, client grants; holders are appointed on the admin pages with the SK PDF), position grants (add document types and client access to existing positions; add only), portal return URLs, API client scopes, TOTP resets, admins (the first admin of an installation; later ones on the admin pages). A file that creates an API client stores its API key and webhook secret encrypted in the client repository. |
| `openbao-update.yml` | installation | `institution.sh update`: creates keys and policy paths added by an upgrade (e.g. `totp-secrets`) on an existing institution. |

Host-level playbooks take the client `group_vars/all.yml`; installation-level playbooks take it plus `instances/<code>.yml` and, after `institution.yml`, `secrets/<code>/tawqi.yml` (later `-e` wins). Every playbook gets `client_dir`. Files under `<client_dir>/secrets/` are encrypted with Ansible Vault. Collections: `ansible-galaxy collection install -r requirements.yml`. Set `ANSIBLE_CONFIG` to this directory's `ansible.cfg` (the client `deploy.sh` does).

## Variables

Host (`group_vars/all.yml`):

| Variable | Used by | Example |
|---|---|---|
| `ssh_permit_root_login` | harden, site | `no` or `prohibit-password` |
| `chrony_sources` | harden, site | list of chrony source lines |
| `journald_system_max_use` | harden, site | `1G` |
| `postgresql_shared_buffers`, `postgresql_effective_cache_size` | site | `1GB`, `3GB` |
| `openbao_version`, `openbao_deb_sha256` | site | release version, e.g. `2.7.3`, and the SHA-256 of its `openbao_<version>_linux_amd64.deb` from the release's GPG-signed `checksums.txt` |
| `openbao_node_id` | site | Raft node id |
| `backup_on_calendar` | site | systemd `OnCalendar`, e.g. `*-*-* 01:30:00` |
| `backup_retention_days` | site | local retention |
| `backup_remote_enabled` | site | `true` / `false`; when `true`, also `backup_remote_target` (rclone `remote:path`), `backup_remote_prune` (`true` / `false`: delete expired remote files; `false` when the remote account may not delete), `backup_remote_retention_days` (only with `backup_remote_prune: true`), `backup_remote_rclone_config` (rclone.conf content), `backup_encryption_passphrase` |
| `nginx_verify_rate`, `nginx_verify_burst` | instance, setup-ssl | `5r/s`, `20` |
| `certbot_email` | setup-ssl | ACME account email |

Installation (`instances/<code>.yml`): `tawqi_code` (`^[a-z0-9]+$`), `tawqi_institution_name`, `tawqi_time_zone`, `tawqi_sign_host`, `tawqi_verify_host`, `tawqi_document_code_prefix` (`^[A-Z0-9]+$`), `tawqi_server_port`, `tawqi_management_port` (distinct across installations; checked against other env files on the host), `tawqi_java_heap_max`, `tawqi_branding_primary_color` and `tawqi_branding_accent_color` (`#rrggbb`; contrast checked at startup), `tawqi_branding_logo` (`.svg` or `.png`, path under the client directory; `instance.yml` copies it to `/opt/tawqi-<code>/logo.<ext>`). Secrets (`secrets/<code>/tawqi.yml`, written by `institution.yml`): `tawqi_db_password`, `tawqi_openbao_role_id`, `tawqi_openbao_secret_id`.

Derived from `tawqi_code` (`vars/instance.yml`, not configurable): user and unit `tawqi-<code>`, database and role `tawqi_<code>`, mounts `pki-<code>` / `transit-<code>`, storage `/var/lib/tawqi/<code>`, verify base URL `https://<verify host>/d/`. Transit key prefix `signer-` and webhook key `webhook-secrets` are fixed by `docker/openbao/institution.sh`.

## Layout on the host

| Path | Content |
|---|---|
| `/opt/tawqi-<code>/tawqi.jar` | release, root-owned, readable by `tawqi-<code>` |
| `/opt/tawqi-<code>/tawqi.env` | every variable of `application-prod.yml`, `root:root 0600` (read by systemd) |
| `/var/lib/tawqi/<code>` | document storage, only writable path of the unit |
| `/etc/openbao/openbao.hcl`, `/var/lib/openbao/raft`, `/var/log/openbao/audit.log` | OpenBao config, Raft data, audit log |
| `/etc/tawqi-backup/` | `backup.conf`, `instances.d/<code>.conf`, OpenBao backup AppRole credentials |
| `/var/backups/tawqi/<UTC timestamp>/` | backup sets |

Ports: `tawqi_server_port` on all interfaces is blocked by ufw; nginx proxies to it over loopback. Management port binds 127.0.0.1 and nginx returns 404 for `/actuator` on both hostnames.

## OpenBao

`site.yml` installs OpenBao from the release `.deb` (checksum pinned, package held) and starts it uninitialised. A restart always leaves it sealed; `tawqi-openbao-seal-check.timer` logs `tawqi-openbao` errors every minute while sealed.

1. `openbao-init.yml`: initialise, unseal, audit log, backup AppRole. The unseal key shares and root token exist only in `<client_dir>/secrets/openbao-init.json`.
2. Per installation, `institution.yml -e local_openssl=<OpenSSL 3.x binary>`: `institution.sh csr`, signing with the root CA in `<client_dir>/secrets/root-ca/` (`docker/openbao/root-ca-openssl.sh`), `institution.sh import`, AppRole secret id, and `secrets/<code>/tawqi.yml`. Commit that file and `secrets/root-ca/issued.log`, then run `instance.yml`.
3. After every restart or reboot: `openbao-unseal.yml`.

## Backup

One run of `/usr/local/sbin/tawqi-backup` (timer `tawqi-backup.timer`) writes, per registered installation, `pg_dump -Fc` then a tar of its storage, and finally one OpenBao Raft snapshot, into one timestamped directory with `SHA256SUMS`. The order makes the set consistent: every document row in a dump has its file in the later archive, and every key referenced by the dumps is in the later snapshot. Local sets older than `backup_retention_days` are deleted. With `backup_remote_enabled`, the set is tarred, encrypted with `gpg --symmetric` (AES256, `backup_encryption_passphrase`) and copied with rclone; with `backup_remote_prune`, remote files older than `backup_remote_retention_days` are deleted.

The snapshot needs an OpenBao token. The script logs in with the `tawqi-backup` AppRole (policy: read `sys/storage/raft/snapshot`) created by `openbao-init.yml`, whose credentials are in `/etc/tawqi-backup/openbao-role-id` and `openbao-secret-id` (root, 0600).

Until these files exist, every backup run fails and logs a `tawqi-backup` error. Restore: `pg_restore -d tawqi_<code>`, untar storage into `/var/lib/tawqi`, `bao operator raft snapshot restore openbao.snap` (the restored OpenBao is sealed with the key shares current at snapshot time).

## Hardening (`common`)

- unattended-upgrades: security pocket only (PGDG excluded; OpenBao is a held `.deb`), no automatic reboot.
- ufw: default deny incoming, allow 22/80/443.
- sshd drop-in `00-tawqi-hardening.conf`: `PasswordAuthentication no`, `KbdInteractiveAuthentication no`, `PermitRootLogin` from `ssh_permit_root_login`. Validated with `sshd -t`; the play fails before writing it if the deploy user has no `authorized_keys`.
- fail2ban `sshd` jail (systemd backend).
- sysctl: rp_filter, no redirects or source routing, syncookies, martian logging, `kptr_restrict=2`, `dmesg_restrict=1`, unprivileged BPF off, protected hardlinks/symlinks/fifos/regular, `suid_dumpable=0`.
- `/etc/modules-load.d/iptable_nat.conf`; `/etc/modprobe.d/dirtyfrag.conf` (esp4, esp6, rxrpc); `/etc/modprobe.d/disable-algif_aead.conf`. Loaded blacklisted modules are unloaded; a module in use fails the play.
- chrony with `chrony_sources`; `tawqi-clock-offset-check.timer` logs a `tawqi-clock` error every 5 minutes while unsynchronised or offset > 1 s.
- journald persistent, capped at `journald_system_max_use`.
- No swap is created. `site.yml` refuses to install OpenBao while swap is active (`disable_mlock = true`).

## Static checks

```
ansible-playbook -i <inventory> --syntax-check <playbook>
ansible-lint
```
