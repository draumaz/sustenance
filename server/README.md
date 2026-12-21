# Sustenance Health Connect Sync Server

A lightweight, self-hosted Docker server (Go + SQLite) that keeps Health Connect nutrition records, burned-calorie records, and daily goals in sync across multiple Android devices running Sustenance.

## Quick Start

```bash
cd server
export SUSTENANCE_AUTH_TOKEN="$(openssl rand -hex 32)"
echo "Token: $SUSTENANCE_AUTH_TOKEN"
docker compose up -d --build
```

### Adding to an existing `docker-compose.yml`

```yaml
services:
  sustenance-server:
    build: https://github.com/draumaz/sustenance.git#feature-server:server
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

Then in Sustenance on each Android device:
1. Open **Settings → Sync server**.
2. Enable **Sync across devices**, enter your server URL (e.g. `https://sustenance.example.com` or `http://192.168.1.50:8080`) and the token.
3. Tap **Test**, then **Sync now**.

> **Networking tip:** Put the container behind HTTPS (Caddy, Nginx, Traefik) or access it over a private Tailscale/WireGuard network. Plain `http://` works on local networks, but avoid exposing unencrypted HTTP on the public internet.

## Environment Variables

| Variable | Default | Description |
| --- | --- | --- |
| `SUSTENANCE_AUTH_TOKEN` | *(required)* | Shared Bearer token used by Sustenance clients. |
| `SUSTENANCE_PORT` | `8080` | HTTP listen port inside the container. |
| `SUSTENANCE_DB_PATH` | `/data/sustenance.db` | SQLite database path (persisted on `/data`). |

## API Endpoints

All `/v1/*` endpoints require `Authorization: Bearer <SUSTENANCE_AUTH_TOKEN>` and support `gzip` request/response compression.

- `GET /` / `GET /health` — Unauthenticated status/liveness probes (`{"status":"ok","version":"1.0.0"}`).
- `GET /v1/ping` — Authenticated status check returning `record_count` and `latest_seq`.
- `POST /v1/sync/push` — Atomically upserts records (`nutrition`, `total_calories_burned`, `goals`) and tombstones.
- `GET /v1/sync/pull?since=<seq>&limit=2000&exclude_device=<device_id>` — Returns ordered changes after `since`.
