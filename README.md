<div align="center"> <img src="img/sust-icon.webp" alt="Sustenance" /> </div>

# Sustenance

Sustenance tracks nutrition, weight, and fasting on Android using [Health Connect](https://developer.android.com/health-connect). You can follow your progress and set goals without an AI key or a sync server.

Optional AI food logging and daily summaries work with **Google AI Studio (Gemini), OpenRouter, OpenAI, Anthropic, or a self-hosted OpenAI-compatible server**.

| Today | Insights | Food details |
|:---:|:---:|:---:|
| ![Daily dashboard](img/sust-today.jpg) | ![Nutrition insights](img/sust-summary.jpg) | ![Food details](img/sust-food.jpg) |

## Track your day

- **Today** shows energy, macros, micronutrients, and weight. Tap a metric for charts and history. Pull down to refresh or pull up past the bottom to see earlier days.
- **Insights** compares your intake with your goals and with yesterday at the same time. Look back over the past seven days or adjust your goals.
- **Settings → Goals → Daily goals** lets you set nutrient targets and a weight goal. A calorie balance goal adjusts your food target as your projected calorie burn changes. The Caloric Balance card compares your intake with calories burned so far and shows how far you are from that goal right now.
- **Settings → Fasting** lets you set a fasting goal, choose how many calories break a fast, and turn on goal notifications. **Strict fasting** blocks photo logging and repeat logs from History during a daily window you choose.

### Intermittent fasting

Turn on **Intermittent fasting** in **Settings → Fasting** and set your fasting goal in hours. Switching it off keeps your saved limit.

- Leave **Calorie limit** blank to use your calorie balance goal. The limit uses calories burned so far today, subtracting a deficit or adding a surplus. With 1,800 kcal burned and a 300 kcal deficit goal, the limit is 1,500 kcal. Burning another 100 kcal raises it to 1,600 kcal and can reopen logging. The app checks again before saving.
- Enter a number for a fixed limit. Today’s Food card fills toward that limit while the balance card keeps tracking your balance goal. Clear the limit to return to automatic updates. Without a balance goal or a fixed limit, logging stays open. If Health Connect can’t supply burn data for an automatic limit, enter a fixed limit or switch fasting off to log.

If a portion would take you over the threshold, Sustenance shows how many calories remain and keeps the review open so you can adjust it. Reaching the threshold exactly saves the meal and starts the fast. While the threshold remains met, Sustenance pauses new food logs until the fasting goal has elapsed from that meal’s recorded time. For example, reaching the threshold at 6 PM with a 16-hour goal pauses logging until 10 AM the next day. Today shows the end time. The daily total resets at midnight, and an active fast continues until it expires. Each day can trigger one fast.

The calculation uses all food calories in Health Connect, including synced meals. During an active fast, a later meal with at least the **Fast-breaking calories** amount restarts the timer and moves the unlock time to a full fasting goal after that meal. Smaller snacks and zero-calorie drinks do not extend the lock. Changing or deleting records recalculates the fast. If **Strict fasting** is also on, both restrictions must end before you can log again.

## Food logging

### Scan a packaged food without an API key

Tap **+ Log** on Today. Both scanning options open an editable Nutrition Facts review. Nothing is saved until you tap **Log food**.

- **Label photo** — Frame one US Nutrition Facts panel, including the serving size in grams or millilitres, calories, total fat, total carbohydrate and protein. Hold still until the label glows and a compact Nutrition Facts panel replaces the detail fields. Tap **Review** to expand it, or dismiss it to return to the fields. You can also submit a single photo from the camera, gallery or share sheet. Label recognition runs on your device even when barcode suggestions are off. Check the name and amount before saving. Dual-column panels are unsupported.
- **Barcode** — Hold the camera over a UPC or EAN until a suggestion appears. Use the usual submit button, now labeled **Review**, to open the product. Dismiss the suggestion to photograph the label instead. The review starts with one serving when available, otherwise 100 g. Drinks measured in ml require explicit per-serving values.
- **Autofill** — Barcode matches fill in the available name, brand, portion and serving description. Your edits take priority. Dismissing the suggestion removes only the autofilled values.
- **Missing values** — Review keeps printed zeros and leaves unknown nutrients blank, including caffeine. Enter the missing amounts yourself or leave them out of Health Connect.

### Set up an optional provider

1. Open **Settings → Food logging AI** and turn on **Use AI for food logging**.
2. Choose a **Provider** and enter an API key if the provider requires one. Sustenance remembers a separate key and model for each provider.
3. Choose a model that accepts images. Tap the check mark beside the key or model to test them together.

| Provider | What to enter in the model field |
| --- | --- |
| [Google AI Studio](https://aistudio.google.com/app/api-keys) | The Gemini model name without the `gemini-` prefix |
| OpenRouter | The full `author/model` ID |
| OpenAI or Anthropic | The model ID used by that provider |
| Self-hosted | The exact model ID on your server, including any tag, e.g. `qwen3-vl:4b` |

For **Self-hosted**, enter the **API base URL** on each device, e.g. `http://server:11434/v1` for Ollama. Replace `server` with a hostname or IP reachable from the phone. Sustenance fetches `/models` from that URL and sends AI requests to `/chat/completions`. Tap **Browse models** to pick or refresh the list. Choose a model that supports photos. If the server does not list models, enter the ID manually. Leave the key blank for an unauthenticated server. Changing the URL clears the saved key. Use HTTPS or a trusted private network and allow local network access if prompted.

For OpenRouter, OpenAI, and Anthropic, **Browse models** lists image-capable models from OpenRouter’s catalog.

### Log a meal

With AI configured, ordinary food photos and unreadable labels go to your selected provider. Recognized labels and barcode matches skip AI even when some nutrients are missing.

- **Batch mode** lets you combine photos, add details such as portion sizes, or describe a meal entirely in text. Turn on **Always batch** to start in this mode every time you tap **+ Log**.
- **History** lets you search for a previous meal and log it again without another AI request. Long-press a food to pin or unpin it.

Review the nutrition estimate, adjust the portion if needed, then tap **Log food** to save the entry to Health Connect.

| Capture a meal | Review the estimate |
|:---:|:---:|
| ![Food camera](img/sust-itemscan.jpg) | ![Serving size and nutrition facts](img/sust-itemlog.jpg) |

### Log caffeine in Tabletka

Check the caffeine amount in the food review. It scales with your portion, and you can edit or clear it before saving. A label can give the amount per serving, per single-serving can or bottle, or per 100 g or 100 ml. AI results may be estimates.

When a compatible Tabletka build is installed, saving a food with caffeine in Health Connect brings up **Log caffeine in Tabletka?** Choose **Log caffeine** to send the food name, milligrams, estimate flag, meal time and a unique log ID directly to Tabletka on this device. **Not now** keeps the food entry and skips the dose. No photo or other nutrients go to Tabletka.

Turn on **Settings → Logging → Always log caffeine in Tabletka** to skip the prompt. This choice stays on this device. Tabletka confirms each saved dose with a short notification when allowed. A later edit or deletion in either app leaves the other journal unchanged.

Both apps need the same signing certificate and build type. You can update them together or in either order. If a previous update interrupted caffeine logging, update Tabletka alone. Your existing Sustenance installation and sharing preference can stay in place.

## AI summaries in Insights

With AI configured, tap **Generate AI summary for today** to request a write-up. If you haven’t logged food today, Insights offers yesterday’s summary when yesterday has entries.

Sustenance saves a successful summary on your device until the local date changes. Opening Insights again, restarting the app, or logging another meal keeps the same write-up for the rest of the day.

## Widgets and Wear OS

- Tap a metric on the nutrition widget to open its details. Tap the fasting widget to open **Settings → Fasting**. With intermittent fasting configured, the widget and Wear OS fasting tile show how many whole calories remain before the cutoff. They show zero during an active fast.
- The Wear OS app and tile display data from your paired phone through the Wearable Data Layer. They work without a self-hosted server.

## Sync across Android devices

The optional [Go and SQLite server](server/README.md) syncs meals, weight records, and daily calorie burn across devices. You can enable **Sync daily goals** and **Sync app settings** separately. Synced settings include fasting rules and pinned foods.

1. Follow the [Docker setup guide](server/README.md#quick-start) to run the server and generate a shared token.
2. On each device, open **Settings → Sync server**, enable **Sync across devices**, and enter the server URL and token.
3. Tap **Test**, then **Sync now**. You can also open the server URL in a browser to view the dashboard.

## Privacy and permissions

- Sustenance reads nutrition, total calories burned, and weight from Health Connect with your permission. Logging meals requires nutrition write access. Sync can also request write access for weight and calories burned. Background reads and older history have separate permissions.
- **Settings → Logging → Barcode suggestions** is on by default. Stable barcode numbers go to [Open Food Facts](https://world.openfoodfacts.org/) for product data ([ODbL terms](https://world.openfoodfacts.org/terms-of-use)). Camera frames stay on the device.
- AI logging sends submitted meal photos and descriptions to your selected provider when there is no usable scan. Recognized labels and matched products go directly to review. Requesting a summary sends your goals, daily totals, and meal details to that provider.
- Sustenance stores your API keys, self-hosted URL, and daily summary locally and excludes them from Android backups and server sync.

## Tech

- Kotlin, Jetpack Compose, Material 3 with dynamic color, and predictive back gestures
- Health Connect, CameraX, bundled ML Kit text recognition and barcode scanning, Glance, WorkManager, and DataStore
- Wear OS Data Layer and ProtoLayout
- Phone and watch require API 30 or later. The phone app targets API 37 and the watch app targets API 36.

## Build on Arch Linux

On an up-to-date x86_64 Arch installation, run [the setup script](scripts/setup-android-arch.sh) as your regular user. It uses `yay` when available, falls back to `pacman`, configures USB access, installs the Android SDK under `~/Android/Sdk` by default, and configures Bash or Zsh. The setup works over SSH without a graphical session.

```bash
bash scripts/setup-android-arch.sh
```

Sign out and back in for USB group membership. Enable USB debugging and authorize the computer, or use `adb pair` and `adb connect` for wireless debugging. From the project directory, run

```bash
. "$HOME/.config/android-dev/env.sh"
./scripts/setup-android-arch.sh --check
./gradlew :app:assembleDebug :wear:assembleDebug
./scripts/setup-android-arch.sh --install app/build/outputs/apk/debug/app-debug.apk PHONE_SERIAL
./scripts/setup-android-arch.sh --install wear/build/outputs/apk/debug/wear-debug.apk WATCH_SERIAL
```

Use the device IDs printed by `--check`. With only one device attached, you can omit the ID. To update an existing signed release, securely transfer the original signing key and configure [keystore.properties](keystore.properties.template) locally. Keep the key and passwords out of Git.

### Test simultaneous updates with Tabletka

Use a test emulator and build the two debug apps with the same key. The script updates both apps together in each order and adds two sample doses to Tabletka’s debug journal. It verifies that imports work without the old permission grant and that Tabletka rejects duplicates and requests from the ADB shell.

```bash
(cd ../tabletka && ./gradlew :app:assembleDebug)
./gradlew :app:assembleDebug :app:assembleDebugAndroidTest
./scripts/check-tabletka-updates.sh emulator-5554
```

Replace `emulator-5554` with the emulator’s ID. If Tabletka is elsewhere, pass the path to its debug APK as the second argument to the script.

## Credits

Special thanks to **GuyOnWifi** for the [heartwood](https://github.com/GuyOnWifi/heartwood) project, from which Sustenance was forked.

## License

[GPL-3.0-or-later](LICENSE) © Eason Huang & draumaz
