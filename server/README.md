# Sustenance Health Connect Sync Server

This self-hosted Go and SQLite server syncs meals, daily calorie burn, and weight across Android devices running Sustenance. You can also sync daily goals and app settings.

## Quick Start

```bash
cd server
export SUSTENANCE_AUTH_TOKEN="$(openssl rand -hex 32)"
echo "Token: $SUSTENANCE_AUTH_TOKEN"
docker compose up -d --build
```

### Adding to an existing `docker-compose.yml`

If you already use Docker Compose, add this service to your configuration. Set `SUSTENANCE_AUTH_TOKEN` as shown above and run `docker compose up -d --build` from the directory containing your Compose file.

```yaml
services:
  sustenance-server:
    build: https://github.com/draumaz/sustenance.git#main:server
    # Or, from a local clone:
    # build: ./server
    container_name: sustenance-sync-server
    restart: unless-stopped
    ports:
      - "8080:8080"
    environment:
      # Generate with: openssl rand -hex 32
      SUSTENANCE_AUTH_TOKEN: "${SUSTENANCE_AUTH_TOKEN}"
      SUSTENANCE_PORT: "8080"
      SUSTENANCE_DB_PATH: "/data/sustenance.db"
    volumes:
      - sustenance_data:/data

volumes:
  sustenance_data:
```

## Update the server

Run these commands from the directory containing your Compose file. Keep the same `SUSTENANCE_AUTH_TOKEN` available in your shell or `.env` file and keep the existing `/data` mount.

- **GitHub build** (`#main:server` above) fetches the latest code from `main` during the build. Skip `git pull`.
- **Local checkout** (including Quick Start) requires a `git pull --ff-only` in the Sustenance checkout before rebuilding.

Rebuild and restart just the sync server. The second command runs only if the build succeeds.

```bash
docker compose build --no-cache sustenance-server &&
docker compose up -d --no-deps sustenance-server
```

Check the server status and version using the published host port. For a mapping of `8082:8080`, replace `8080` in the URL with `8082` and leave `SUSTENANCE_PORT` at `8080`.

```bash
curl -fsS http://localhost:8080/health
```

## Troubleshoot SQLite “out of memory (14)”

If startup logs show `unable to open database file: out of memory (14)`, check write permissions first. The server runs as UID `10001`. SQLite needs write access to both the database and its directory to create journal files.

For a **bind mount** such as `./sustenance/data:/data`, Docker may have created the host directory as root. From the Compose directory, run the following with the actual host path on the left side of your mount. Only use recursive ownership changes on a directory dedicated to Sustenance.

```bash
docker compose stop sustenance-server &&
sudo mkdir -p ./sustenance/data &&
sudo chown -R 10001:10001 ./sustenance/data &&
docker compose up -d --no-deps sustenance-server
docker compose logs --tail=20 sustenance-server
```

The default **named volume** (`sustenance_data:/data`) is managed by Docker. Skip the host directory commands for that setup. To check whether the server user can write to the mounted directory, run

```bash
docker compose run --rm --no-deps --entrypoint sh sustenance-server -c 'id && ls -ld /data && test -w /data'
```

## Connect a device

Repeat these steps on each Android device.

1. Open **Settings → Sync server**.
2. Enable **Sync across devices**, enter your server URL (e.g. `https://sustenance.example.com` or `http://192.168.1.50:8080`) and the token.
3. Tap **Test**, then **Sync now**.

Open the server URL in a browser and enter the same token to view your dashboard.

> Put the container behind HTTPS (Caddy, Nginx, Traefik) or access it over a private Tailscale/WireGuard network. Plain `http://` works on local networks, but avoid exposing unencrypted HTTP on the public internet.

## Environment Variables

| Variable | Default | Description |
| --- | --- | --- |
| `SUSTENANCE_AUTH_TOKEN` | *(required)* | Shared Bearer token used by Sustenance clients. |
| `SUSTENANCE_PORT` | `8080` | HTTP listen port inside the container. |
| `SUSTENANCE_DB_PATH` | `/data/sustenance.db` | SQLite database path (persisted on `/data`). |

## API Endpoints

All `/v1/*` endpoints require `Authorization: Bearer <SUSTENANCE_AUTH_TOKEN>` and support `gzip` request/response compression.

- `GET /` — Serves the web dashboard. Data requests require the token.
- `GET /health` — Returns server status and version without authentication.
- `GET /v1/dashboard` and `GET /v1/calendar` — Provide daily and calendar data for the dashboard.
- `GET /v1/ping` — Authenticated status check returning `record_count` and `latest_seq`.
- `POST /v1/sync/push` — Atomically upserts records (`nutrition`, `total_calories_burned`, `weight`, `goals`, `settings`) and tombstones.
- `GET /v1/sync/pull?since=<seq>&limit=2000&exclude_device=<device_id>` — Returns ordered changes after `since`.
