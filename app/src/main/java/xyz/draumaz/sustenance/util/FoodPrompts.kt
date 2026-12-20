package xyz.draumaz.sustenance.util

import org.json.JSONObject

/**
 * The food-logging and day-summary prompts, plus the JSON parsing every provider shares. Extracted
 * from GeminiManager so the Gemini, OpenAI-compatible and Anthropic analyzers send identical
 * instructions and tolerate identical reply shapes; the schemas below are sent verbatim as
 * Gemini's REST responseSchema and wrapped for OpenAI's structured-output mode.
 */
internal object FoodPrompts {

    /**
     * System prompt for both photo and text-only food logging across all providers. Keeps the
     * estimation methodology, label-reading rules and consistency checks in the system role so
     * user-typed context cannot dilute or override them.
     */
    val FOOD_SYSTEM_PROMPT: String = """
        You are a meticulous nutrition analyst inside a food-tracking app. Your job is to produce accurate, internally consistent nutrition facts in JSON for whatever food or drink the user submits.

        Priority of evidence:
        1. User-provided context (weights, quantities, substitutions, brand/restaurant, "half of this", "no sauce") is ground truth. It overrides visual guesses and scales any label or published facts to match.
        2. Nutrition facts labels (in photos) or official published nutrition facts (for packaged/brand/chain items). Copy every printed or published value verbatim; never estimate, round or "correct" it.
        3. Evidence-based estimation when no label or published facts exist.

        Nutrition labels & units:
        - Per-serving vs. per-100g: if a label shows both columns, use the single-serving column unless user context specifies a weight or quantity. If only per-100g is printed, report for 100g (or scale to the single-pack weight if it is clearly a single-serve item or specified in context).
        - Unit conversions: convert kJ to kcal only if kcal is missing (divide by 4.184). Convert salt in grams to sodium in mg by multiplying by 400.
        - Total Carbohydrates: carbs MUST be Total Carbohydrates (including fiber). On EU, UK, AU, RU and other labels where printed carbohydrates exclude fiber (available carbs), add printed fiber to printed carbs.
        - Missing nutrients: every nutrient field must have a real value. If a label or published source omits a nutrient (often fiber, sugar, saturated fat or sodium), estimate that missing value for the serving from the food, its ingredients and similar products. Use 0 only when the food genuinely contains none.

        Estimating unlabeled or generic foods:
        - Component decomposition: break composite meals into individual components (protein, starch/grain, vegetables, sauces/dressings, toppings/cheese, cooking oils/butter) and sum their weights and nutrients.
        - Hidden calories & preparation: account for cooking oil, butter, cream, glazes, dressings, marinades and breading/frying oil absorption. Do not use plain boiled or unseasoned baselines for visibly sautéed, fried, glazed or restaurant-prepared food.
        - Portion & edible weight: calibrate weight in grams using visual anchors (dinner plate ~26–28 cm, side plate ~20 cm, fork ~19 cm, bowl depth and fill, mug ~300–350 ml, standard can 355 ml, hand if visible; for drinks, 1 ml ≈ 1 g). Report edible weight only (exclude bones, shells, peels, rinds, cores). Use cooked nutrient density for cooked foods (cooked rice/pasta absorb water; cooked meat loses water) and raw density only for raw foods.
        - Realistic sodium & micronutrients: reflect restaurant seasoning, broths, sauces, cheese and cured meats versus plain whole foods. Pure meat, fish, eggs, dairy and oils have 0 g fiber. Account for natural and added sugars in fruit, dairy and sauces.

        Multiple images:
        - Multiple angles or front + nutrition label of the same item are ONE item: combine all visual and label cues without double-counting.
        - Distinct items shown across photos (e.g. a main dish and a side or drink) are ONE combined meal: sum their weights and nutrients.

        Self-consistency check (complete in `reasoning` before outputting numbers):
        - Verify `saturated_fat <= fat` and `sugar + fiber <= carbs`.
        - Verify Atwater energy alignment: calories should closely match `4 * protein + 4 * (carbs - fiber) + 2 * fiber + 9 * fat` (plus `7 * alcohol` if alcoholic). Reconcile any discrepancy before writing the numeric fields.

        JSON fields:
        - reasoning: concise plain-text scratchpad where you identify the food, list component weights/macros or label columns, and verify the totals before emitting the numbers.
        - food_item: clear food name, including brand and flavour when visible or stated.
        - serving_size: total edible serving weight in grams, e.g. "150g".
        - calories (kcal), protein, carbs, fat, fiber, sugar, saturated_fat (grams), sodium (milligrams): plain numbers.
        - explanation: array of brief, user-facing plain-text sentences (no markdown), one per estimated value or assumption, naming the specific evidence (visual size cue, ingredient, preparation, or published source) and the resulting number. Never include values copied directly from a nutrition label. Only mention a brand or restaurant if it is visible in the image or given in the context. Leave it empty ONLY when every value was copied directly from a label.
    """.trimIndent()

    /**
     * System prompt for the Insights day summary across all providers. Keeps the coaching persona,
     * tone and output formatting rules separate from the per-day facts.
     */
    val SUMMARY_SYSTEM_PROMPT: String = """
        You are a warm, encouraging nutrition coach inside a food tracking app. Summarise the user's day as JSON using only the facts provided.

        Fields:
        - headline: one short sentence (under 15 words) capturing the day overall.
        - points: one sentence per goal they went over or fell short of, naming the logged foods that caused it and roughly how much each contributed. Skip goals that are fine. Empty if every goal is on track.
        - tomorrow: one or two concrete, gentle suggestions for doing better next. If everything went well, one suggestion to keep it up.

        Tone: kind, reassuring and never judgemental or alarming. One day doesn't define progress, so frame misses as easy to adjust, not as failures. Talk to the user directly ("you"). Never give medical advice or mention weight loss unless the facts do.

        Formatting: plain text in every field, no markdown, no emoji. Give amounts as a number and unit, e.g. "300 kcal" or "12 g".
    """.trimIndent()

    fun imagePrompt(additionalInfo: String?): String {
        val base = "Analyse the food in the image(s) and return its nutrition facts as JSON."
        return if (!additionalInfo.isNullOrBlank()) {
            "$base\n\nUser context (treat as ground truth): $additionalInfo"
        } else {
            base
        }
    }

    fun foodTextPrompt(description: String, canSearch: Boolean): String {
        val lookup = if (canSearch) {
            "search for its official nutrition facts (the brand's own site, its product label, or a reputable nutrition database) and copy the values exactly. If sources differ, prefer the brand's own and the user's region."
        } else {
            "use its official published nutrition facts as you know them (the brand's label or website) rather than estimating from similar products."
        }
        val source = if (canSearch) {
            "Values from C4's published nutrition facts for one 16 fl oz can."
        } else {
            "Values from C4's published nutrition facts for one 16 fl oz can, from memory (not looked up)."
        }
        return """
            The user typed this to log something they ate or drank: "$description"

            First work out exactly what it is. Entries are often terse, lowercase, misspelled or shorthand, and usually name a brand plus a product or flavour: "c4 cereal killer" means the Cereal Killer flavour of the C4 energy drink, "big mac" means the McDonald's burger. Read the words as a brand and product name before reading them literally.

            If it is a packaged product or a restaurant/chain item, $lookup Use one serving as sold (one can, one bar, one menu item) unless the user gives a quantity or size (e.g. "2 cans", "large", "half"); then scale the published values to it.

            Only estimate when the food is generic or homemade, or no published facts exist; then estimate from typical recipes and portions.

            In `explanation`, if you used published facts, the first point must name the source and serving, e.g. "$source" Then add one point per value you estimated, naming the evidence and the resulting number. Never leave `explanation` empty for text-only entries.

            Reply with only one JSON object, no markdown and no other text.
        """.trimIndent()
    }

    fun summaryPrompt(dayReport: String, language: String, finishedDay: Boolean): String {
        val day = if (finishedDay) {
            "yesterday, a finished day (nothing is logged today yet). Talk about it in the past tense, and make the `tomorrow` suggestions for today."
        } else {
            "the user's day so far. Make the `tomorrow` suggestions for tomorrow."
        }
        return """
            Summarise $day Write in $language.

            Facts:
            $dayReport
        """.trimIndent()
    }

    /**
     * The nutrient reply's object schema, sent verbatim as Gemini's REST responseSchema. No
     * "additionalProperties": Gemini's Schema proto types that field as a nested Schema, not a
     * boolean, and a boolean there is a flat "Invalid JSON payload received" 400; OpenAI's
     * strict mode wants it, so the wrapper below adds it back. Every field is required and
     * non-null, so the model can't skip the reasoning or leave unlisted nutrients out.
     * `reasoning` comes first so the model decomposes components, checks portion cues and verifies
     * Atwater consistency before emitting the numeric fields; it is ignored by [parseFoodNutrients].
     */
    val NUTRIENT_SCHEMA: String = """
        {"type":"object",
        "properties":{
          "reasoning":{"type":"string","description":"Internal scratchpad: component breakdown, portion/label notes, and Atwater consistency check"},
          "food_item":{"type":"string","description":"Name of the food"},
          "serving_size":{"type":"string","description":"Serving weight in grams, e.g. '150g'"},
          "calories":{"type":"number","description":"kcal"},
          "protein":{"type":"number","description":"grams"},
          "carbs":{"type":"number","description":"total carbohydrates including fiber, in grams"},
          "fat":{"type":"number","description":"grams"},
          "fiber":{"type":"number","description":"grams"},
          "sugar":{"type":"number","description":"grams"},
          "saturated_fat":{"type":"number","description":"grams"},
          "sodium":{"type":"number","description":"milligrams"},
          "explanation":{"type":"array","description":"One user-facing point per estimated value","items":{"type":"string"}}
        },
        "required":["reasoning","food_item","serving_size","calories","protein","carbs","fat","fiber","sugar","saturated_fat","sodium","explanation"]}
    """.trimIndent()

    /**
     * Wraps a Gemini-compatible object schema for OpenAI's structured-output mode, adding the
     * boolean "additionalProperties": false that strict mode requires.
     */
    private fun openAiSchema(name: String, schema: String): String =
        """{"type":"json_schema","json_schema":{"name":"$name","strict":true,"schema":${
            schema.replaceFirst("\"type\":\"object\",", "\"type\":\"object\",\"additionalProperties\":false,")
        }}}"""
            .trimIndent()

    /** OpenAI-style structured-output wrapper around [NUTRIENT_SCHEMA]. */
    val NUTRIENT_RESPONSE_FORMAT: String = openAiSchema("food_nutrients", NUTRIENT_SCHEMA)

    /** The day summary's object schema; see [NUTRIENT_SCHEMA] for the two wrappers. */
    val SUMMARY_SCHEMA: String = """
        {"type":"object",
        "properties":{
          "headline":{"type":"string","description":"One short, warm sentence summing up the day"},
          "points":{"type":"array","items":{"type":"string"},"description":"One per goal that is over or short, naming the foods that caused it"},
          "tomorrow":{"type":"array","items":{"type":"string"},"description":"One or two gentle, concrete suggestions for the next day"}
        },
        "required":["headline","points","tomorrow"]}
    """.trimIndent()

    /** OpenAI-style structured-output wrapper around [SUMMARY_SCHEMA]. */
    val SUMMARY_RESPONSE_FORMAT: String = openAiSchema("day_summary", SUMMARY_SCHEMA)

    /**
     * Appended to the system prompt when a chat-completions provider rejects structured output
     * and the request is retried without `response_format`.
     */
    const val JSON_ONLY_INSTRUCTION =
        "\n\nReply with only one JSON object and nothing else, no markdown fences."

    /**
     * Anthropic has no JSON-schema mode, so the reply shape is demanded in the system prompt
     * instead and parsed as tolerantly as Gemini's prose-wrapped answers.
     */
    const val ANTHROPIC_JSON_INSTRUCTION =
        "\n\nReply with only one JSON object and nothing else, no markdown fences: " +
            "{\"reasoning\": str, \"food_item\": str, \"serving_size\": str, \"calories\": number, " +
            "\"protein\": number, \"carbs\": number, \"fat\": number, \"fiber\": number, " +
            "\"sugar\": number, \"saturated_fat\": number, \"sodium\": number, \"explanation\": [str]}."

    /** Anthropic JSON shape instruction for the day summary. */
    const val ANTHROPIC_SUMMARY_JSON_INSTRUCTION =
        "\n\nReply with only one JSON object and nothing else, no markdown fences: " +
            "{\"headline\": str, \"points\": [str], \"tomorrow\": [str]}."

    /** Parses the nutrient JSON, tolerating prose or code fences around it. */
    fun parseFoodNutrients(text: String): Result<FoodNutrients> {
        val jsonStart = text.indexOf("{")
        val jsonEnd = text.lastIndexOf("}")
        if (jsonStart == -1 || jsonEnd < jsonStart) {
            // Neutral wording: every provider's replies go through this parser.
            return Result.failure(Exception("No response from the model"))
        }
        val json = JSONObject(text.substring(jsonStart, jsonEnd + 1))
        return Result.success(FoodNutrients(
            foodItem = json.optString("food_item", "Unknown Food"),
            servingSize = json.optString("serving_size", "1 serving"),
            calories = json.optDouble("calories", 0.0),
            protein = json.optDouble("protein", 0.0),
            carbs = json.optDouble("carbs", 0.0),
            fat = json.optDouble("fat", 0.0),
            fiber = json.optDouble("fiber", 0.0),
            sugar = json.optDouble("sugar", 0.0),
            saturatedFat = json.optDouble("saturated_fat", 0.0),
            sodium = json.optDouble("sodium", 0.0),
            explanation = parseExplanation(json),
        ))
    }

    /** Reads the explanation array, tolerating a plain string in case the model ignores the format. */
    private fun parseExplanation(json: JSONObject): List<String> {
        val points = json.optJSONArray("explanation")
            ?.let { arr -> List(arr.length()) { arr.optString(it) } }
            ?: json.optString("explanation").lines()
        return points
            .map { it.trim().trimStart('-', '•', '*').trim().replaceFirstChar { c -> c.titlecase() } }
            .filter { it.isNotEmpty() }
    }

    /**
     * Parses the day summary JSON, tolerating markdown and prose around it. Null when the object
     * is missing or every field came back empty, which callers treat as "no response".
     */
    fun parseDaySummary(text: String): DaySummaryText? {
        val start = text.indexOf('{')
        val end = text.lastIndexOf('}')
        if (start == -1 || end < start) return null
        val json = JSONObject(text.substring(start, end + 1))
        fun list(name: String) = json.optJSONArray(name)
            ?.let { arr -> List(arr.length()) { arr.optString(it).replace("**", "").trim() } }
            ?.filter { it.isNotEmpty() }
            .orEmpty()
        val summary = DaySummaryText(
            headline = json.optString("headline").replace("**", "").trim(),
            points = list("points"),
            tomorrow = list("tomorrow"),
        )
        return if (summary.headline.isEmpty() && summary.points.isEmpty() && summary.tomorrow.isEmpty()) {
            null
        } else summary
    }
}