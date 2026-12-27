<div align="center"> <img src="img/sust-icon.webp" alt="Sustenance" /> </div>

# Sustenance

Sustenance tracks nutrition, weight, and fasting on Android using [Health Connect](https://developer.android.com/health-connect). You can follow your progress and set goals without an AI key or a sync server.

Optional AI food logging and daily summaries work with **Google AI Studio (Gemini), OpenRouter, OpenAI, or Anthropic**.

| Today | Insights | Food details |
|:---:|:---:|:---:|
| ![Daily dashboard](img/sust-today.jpg) | ![Nutrition insights](img/sust-summary.jpg) | ![Food details](img/sust-food.jpg) |

## Track your day

- **Today** shows energy, macros, micronutrients, and weight. Tap a metric for charts and history. Pull down to refresh or pull up past the bottom to see earlier days.
- **Insights** compares your intake with your goals and with yesterday at the same time. Look back over the past seven days or adjust your goals.
- **Settings → Goals → Daily goals** lets you set nutrient targets and a weight goal. A calorie balance goal adjusts your food target as your projected calorie burn changes.
- **Settings → Fasting** lets you set a fasting goal, choose how many calories break a fast, and turn on goal notifications. **Strict fasting** blocks photo logging and repeat logs from History during a daily window you choose.

## Food logging

### Set up a provider

1. Open **Settings → Food logging AI** and turn on **Log food from photos**.
2. Choose a **Provider** and enter an API key from that provider. Sustenance remembers a separate key and model for each provider.
3. Choose a model that accepts images. Tap the check mark beside the key or model to test them together.

| Provider | What to enter in the model field |
| --- | --- |
| [Google AI Studio](https://aistudio.google.com/app/api-keys) | The Gemini model name without the `gemini-` prefix |
| OpenRouter | The full `author/model` ID |
| OpenAI or Anthropic | The model ID used by that provider |

For OpenRouter, OpenAI, and Anthropic, **Browse models** lists image-capable models from OpenRouter’s catalog.

### Log a meal

Tap **+ Log** on Today to take a photo or choose one from your gallery. You can also share images to Sustenance from another app.

- **Batch mode** lets you combine photos, add details such as portion sizes, or describe a meal entirely in text. Turn on **Always batch** to start in this mode every time you tap **+ Log**.
- **History** lets you search for a previous meal and log it again without another AI request. Long-press a food to pin or unpin it.

Review the nutrition estimate, adjust the serving weight if needed, then tap **Log food** to save the entry to Health Connect.

| Capture a meal | Review the estimate |
|:---:|:---:|
| ![Food camera](img/sust-itemscan.jpg) | ![Serving size and nutrition facts](img/sust-itemlog.jpg) |

## AI summaries in Insights

With AI configured, tap **Generate AI summary for today** to request a write-up. If you haven’t logged food today, Insights offers yesterday’s summary when yesterday has entries.

Sustenance saves a successful summary on your device until the local date changes. Opening Insights again, restarting the app, or logging another meal keeps the same write-up for the rest of the day.

## Widgets and Wear OS

- Tap a metric on the nutrition widget to open its details. Tap the fasting widget to open **Settings → Fasting**.
- The Wear OS app and tile display data from your paired phone through the Wearable Data Layer. They work without a self-hosted server.

## Sync across Android devices

The optional [Go and SQLite server](server/README.md) syncs meals, weight records, and daily calorie burn across devices. You can enable **Sync daily goals** and **Sync app settings** separately. Synced settings include fasting rules and pinned foods.

1. Follow the [Docker setup guide](server/README.md#quick-start) to run the server and generate a shared token.
2. On each device, open **Settings → Sync server**, enable **Sync across devices**, and enter the server URL and token.
3. Tap **Test**, then **Sync now**. You can also open the server URL in a browser to view the dashboard.

## Privacy and permissions

- Sustenance reads nutrition, total calories burned, and weight from Health Connect with your permission. Logging meals requires nutrition write access. Sync can also request write access for weight and calories burned. Background reads and older history have separate permissions.
- AI logging sends your photos and typed descriptions to the provider you select. Requesting a summary sends your goals, daily totals, and meal details to that provider.
- Sustenance stores your API keys and daily summary locally and excludes both from Android backups and server sync.

## Tech

- Kotlin, Jetpack Compose, Material 3 with dynamic color, and predictive back gestures
- Health Connect, CameraX, Glance, WorkManager, and DataStore
- Wear OS Data Layer and ProtoLayout
- Phone and watch require API 30 or later. The phone app targets API 37 and the watch app targets API 36.

## Credits

Special thanks to **GuyOnWifi** for the [heartwood](https://github.com/GuyOnWifi/heartwood) project, from which Sustenance was forked.

## License

[GPL-3.0-or-later](LICENSE) © Eason Huang & draumaz
