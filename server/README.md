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
