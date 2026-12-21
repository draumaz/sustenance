<div align="center"> <img src="img/sust-icon.webp" alt="Sustenance" /> </div>

# Sustenance

A private, local nutrition tracker for Android, powered by [Health Connect](https://developer.android.com/health-connect).

By default, Sustenance is read-only and beautifully displays your Health Connect data with
customizable goals.

And if you supply an AI Studio API key, Sustenance can talk to Gemini to log data, too.

---

## Gallery

|             Today Screen             |          Insights View          |         Food Details          |
|:-----------------------------------:|:-------------------------------:|:-----------------------------:|
|  ![Home](img/sust-today.jpg)  | ![Search](img/sust-summary.jpg) | ![List](img/sust-food.jpg) |

---

## Features
- **Home**: view your daily progress with context-aware greetings and helpful chips.
- **Summary**: daily averages vs. goals you set, with progress rings and
  comparison to yesterday.
- **Pull-to-Yesterday**: pull up from the dashboard to quickly view previous days.

## Food logging

By adding a [Google AI Studio-formatted API key](https://aistudio.google.com/app/api-keys), Sustenance is
able to analyze photos of food items and write
relevant nutritional information to Health Connect.

|           Scan Item            |            Log Item             |
|:------------------------------:|:-------------------------------:|
| ![Home](img/sust-itemscan.jpg) | ![Search](img/sust-itemlog.jpg) |

---

## Multi-device sync (`sustenance-server`)

Health Connect stays local to each Android device. To keep nutrition logs, daily burned calories, and goals synced across multiple devices, you can self-host the lightweight Go + SQLite sync server in [`server/`](server/README.md).

Add `sustenance-server` to an existing `docker-compose.yml` (or run [`server/docker-compose.yml`](server/docker-compose.yml) standalone):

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

Start it with `docker compose up -d`, then in Sustenance on each device open **Settings → Sync server**, enter your server URL and `SUSTENANCE_AUTH_TOKEN`, tap **Test**, and **Sync now**.

---

## Tech

- Kotlin, Jetpack Compose, Material 3 (dynamic color)
- `androidx.health.connect:connect-client` for all nutrition and energy reads
- `androidx.camera` for scanning, `androidx.glance` widgets
- WorkManager for periodic refresh, Predictive Back support
- DataStore for goals
- `minSdk 30`, `targetSdk 36`

## Privacy

Sustenance requests only Health Connect **read/write** permissions for Nutrition and Energy.
- By default, AI logging features are not used and must be explicitly enabled.

## Credits
Special thanks to **GuyOnWifi** for the [heartwood](https://github.com/GuyOnWifi/heartwood) project, from which Sustenance was forked.

## License

[GPL-3.0-or-later](LICENSE) © Eason Huang & draumaz
