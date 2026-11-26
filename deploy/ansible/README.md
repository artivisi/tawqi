# Tawqi Ansible deployment

Installs one or more Tawqi installations (one per institution, `docs/deployment.md`) on one Ubuntu host with shared PostgreSQL 17 and Vault. Installation-specific values live in a private client repository; these playbooks contain none and fail naming any required variable that is missing, empty or still `CHANGE_ME`.

## Playbooks

| Playbook | Scope | Does |
|---|---|---|
| `harden.yml` | host | `common` role only. No application component; runs on a small host. |
| `site.yml` | host | `common`, `postgresql`, `vault`, `nginx` (base), `backup` (host timer). Refuses hosts under 2 vCPU / 3600 MB RAM and hosts with active swap. |
| `instance.yml` | installation | Database + role, system user, `/opt/tawqi-<code>`, `/var/lib/tawqi/<code>`, env file, systemd unit, nginx server blocks, backup registration. |
| `deploy.yml` | installation | Uploads `tawqi_jar_path`, restarts, waits for liveness, restores the previous jar if the new one does not become live, then reports readiness. |
| `setup-ssl.yml` | installation | One Let's Encrypt certificate `tawqi-<code>` for both hostnames (HTTP-01 webroot), then renders the TLS server blocks. |
| `backup.yml` | host | Runs `tawqi-backup.service` now. |

Host-level playbooks take the client `group_vars/all.yml`; installation-level playbooks take it plus `instances/<code>.yml` (later `-e` wins). Collections: `ansible-galaxy collection install -r requirements.yml`. Set `ANSIBLE_CONFIG` to this directory's `ansible.cfg` (the client `deploy.sh` does).

## Variables

Host (`group_vars/all.yml`):

| Variable | Used by | Example |
|---|---|---|
| `ssh_permit_root_login` | harden, site | `no` or `prohibit-password` |
| `chrony_sources` | harden, site | list of chrony source lines |
| `journald_system_max_use` | harden, site | `1G` |
| `postgresql_shared_buffers`, `postgresql_effective_cache_size` | site | `1GB`, `3GB` |
| `vault_version` | site | exact apt version, e.g. `1.21.1-1` (`apt-cache madison vault`) |
| `vault_node_id` | site | Raft node id |
| `backup_on_calendar` | site | systemd `OnCalendar`, e.g. `*-*-* 01:30:00` |
| `backup_retention_days` | site | local retention |
| `backup_remote_enabled` | site | `true` / `false`; when `true`, also `backup_remote_target` (rclone `remote:path`), `backup_remote_retention_days`, `backup_remote_rclone_config` (rclone.conf content), `backup_encryption_passphrase` |
| `nginx_verify_rate`, `nginx_verify_burst` | instance, setup-ssl | `5r/s`, `20` |
| `certbot_email` | setup-ssl | ACME account email |

Installation (`instances/<code>.yml`): `tawqi_code` (`^[a-z0-9]+$`), `tawqi_institution_name`, `tawqi_time_zone`, `tawqi_sign_host`, `tawqi_verify_host`, `tawqi_document_code_prefix` (`^[A-Z0-9]+$`), `tawqi_server_port`, `tawqi_management_port` (distinct across installations; checked against other env files on the host), `tawqi_java_heap_max`, `tawqi_db_password`, `tawqi_vault_role_id`, `tawqi_vault_secret_id`.

Derived from `tawqi_code` (`vars/instance.yml`, not configurable): user and unit `tawqi-<code>`, database and role `tawqi_<code>`, mounts `pki-<code>` / `transit-<code>`, storage `/var/lib/tawqi/<code>`, verify base URL `https://<verify host>/d/`. Transit key prefix `signer-` and webhook key `webhook-secrets` are fixed by `docker/vault/institution.sh`.

## Layout on the host

| Path | Content |
|---|---|
| `/opt/tawqi-<code>/tawqi.jar` | release, root-owned, readable by `tawqi-<code>` |
| `/opt/tawqi-<code>/tawqi.env` | every variable of `application-prod.yml`, `root:root 0600` (read by systemd) |
| `/var/lib/tawqi/<code>` | document storage, only writable path of the unit |
| `/etc/vault.d/vault.hcl`, `/var/lib/vault/raft` | Vault config and Raft data |
| `/etc/tawqi-backup/` | `backup.conf`, `instances.d/<code>.conf`, Vault backup AppRole credentials |
| `/var/backups/tawqi/<UTC timestamp>/` | backup sets |

Ports: `tawqi_server_port` on all interfaces is blocked by ufw; nginx proxies to it over loopback. Management port binds 127.0.0.1 and nginx returns 404 for `/actuator` on both hostnames.

## Vault (operator steps, not automated)

`site.yml` installs Vault and starts it uninitialised. A restart always leaves it sealed; `tawqi-vault-seal-check.timer` logs `tawqi-vault` errors every minute while sealed.

1. Initialise once, on the host:
   ```
   export VAULT_ADDR=http://127.0.0.1:8200
   vault operator init -key-shares=5 -key-threshold=3
   ```
   Give each of the five unseal key shares to a different named key holder; record who holds which share in the written unseal procedure. Store the initial root token offline; revoke it after bootstrap (`vault token revoke <token>`) and generate a new one with `vault operator generate-root` when needed.
2. Unseal: three key holders each run `vault operator unseal`.
3. Enable the audit log: `vault audit enable file file_path=/var/log/vault/audit.log`.
4. Per institution (`docs/deployment.md`, "Vault bootstrap"), with `VAULT_TOKEN` set to a root or admin token:
   ```
   sh institution.sh csr <code> "<institution name>" <code>.csr
   # on the offline Vault:
   sh root-ca.sh sign <code>.csr <code>.pem
   # back on the host:
   sh institution.sh import <code> "<institution name>" <code>.pem <verify host>
   vault read -field=role_id auth/approle/role/tawqi-<code>/role-id
   vault write -f -field=secret_id auth/approle/role/tawqi-<code>/secret-id
   ```
   Put role-id and secret-id into `tawqi_vault_role_id` / `tawqi_vault_secret_id` of the installation file, then run `instance.yml`.

## Backup

One run of `/usr/local/sbin/tawqi-backup` (timer `tawqi-backup.timer`) writes, per registered installation, `pg_dump -Fc` then a tar of its storage, and finally one Vault Raft snapshot, into one timestamped directory with `SHA256SUMS`. The order makes the set consistent: every document row in a dump has its file in the later archive, and every key referenced by the dumps is in the later snapshot. Local sets older than `backup_retention_days` are deleted. With `backup_remote_enabled`, the set is tarred, encrypted with `gpg --symmetric` (AES256, `backup_encryption_passphrase`) and copied with rclone; remote files older than `backup_remote_retention_days` are deleted.

The snapshot needs a Vault token. The script logs in with a dedicated AppRole whose credentials the operator writes on the host; they are never in Ansible variables:

```
vault policy write tawqi-backup - <<'EOF'
path "sys/storage/raft/snapshot" { capabilities = ["read"] }
EOF
vault write auth/approle/role/tawqi-backup token_policies=tawqi-backup token_ttl=15m token_max_ttl=30m
sudo install -m 0600 /dev/null /etc/tawqi-backup/vault-role-id
sudo install -m 0600 /dev/null /etc/tawqi-backup/vault-secret-id
vault read -field=role_id auth/approle/role/tawqi-backup/role-id | sudo tee /etc/tawqi-backup/vault-role-id > /dev/null
vault write -f -field=secret_id auth/approle/role/tawqi-backup/secret-id | sudo tee /etc/tawqi-backup/vault-secret-id > /dev/null
```

Until these files exist, every backup run fails and logs a `tawqi-backup` error. Restore: `pg_restore -d tawqi_<code>`, untar storage into `/var/lib/tawqi`, `vault operator raft snapshot restore vault.snap` (the restored Vault is sealed with the key shares current at snapshot time).

## Hardening (`common`)

- unattended-upgrades: security pocket only (PGDG and HashiCorp excluded), no automatic reboot.
- ufw: default deny incoming, allow 22/80/443.
- sshd drop-in `00-tawqi-hardening.conf`: `PasswordAuthentication no`, `KbdInteractiveAuthentication no`, `PermitRootLogin` from `ssh_permit_root_login`. Validated with `sshd -t`; the play fails before writing it if the deploy user has no `authorized_keys`.
- fail2ban `sshd` jail (systemd backend).
- sysctl: rp_filter, no redirects or source routing, syncookies, martian logging, `kptr_restrict=2`, `dmesg_restrict=1`, unprivileged BPF off, protected hardlinks/symlinks/fifos/regular, `suid_dumpable=0`.
- `/etc/modules-load.d/iptable_nat.conf`; `/etc/modprobe.d/dirtyfrag.conf` (esp4, esp6, rxrpc); `/etc/modprobe.d/disable-algif_aead.conf`. Loaded blacklisted modules are unloaded; a module in use fails the play.
- chrony with `chrony_sources`; `tawqi-clock-offset-check.timer` logs a `tawqi-clock` error every 5 minutes while unsynchronised or offset > 1 s.
- journald persistent, capped at `journald_system_max_use`.
- No swap is created. `site.yml` refuses to install Vault while swap is active (`disable_mlock = true`).

## Static checks

```
ansible-playbook -i <inventory> --syntax-check <playbook>
ansible-lint
```
