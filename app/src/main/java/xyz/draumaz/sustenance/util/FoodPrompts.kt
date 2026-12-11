package xyz.draumaz.sustenance.util

import org.json.JSONArray
import org.json.JSONObject

/**
 * The food-logging and day-summary prompts, plus the JSON parsing every provider shares. Extracted
 * from GeminiManager so the Gemini, OpenAI-compatible and Anthropic analyzers send identical
 * instructions and tolerate identical reply shapes; the schemas below are sent verbatim as
 * Gemini's REST responseSchema and wrapped for OpenAI's structured-output mode.
 */
internal object FoodPrompts {

    fun imagePrompt(additionalInfo: String?): String {
        var prompt = """
            Return the nutrients for the food in the image(s) as JSON: food_item, serving_size (weight in grams, e.g. '150g'), calories (kcal), protein, carbs, fat, fiber, sugar, saturated_fat (all in grams), sodium (in milligrams), explanation. Use plain numbers for nutrient values.

            Nutrition labels come first. If any image shows a nutrition facts label, copy every value printed on it exactly, for the serving size printed on it. Never estimate, round or "correct" a value the label shows. Convert units only where needed (kJ to kcal only if kcal is missing; salt in grams to sodium in mg by multiplying by 400).

            Every nutrient field must have a real value. If the label leaves a nutrient out (often fiber, sugar, saturated fat or sodium), estimate it for that serving from the food, its ingredients and similar products. Don't return 0 just because a value isn't printed; use 0 only when the food genuinely contains none.

            Without a label, estimate everything from what you see.

            explanation is an array of plain-text points (no markdown), one per value you estimated rather than read from a label. Never include values read from a label. Each point is one brief sentence naming the specific evidence (restaurant or brand, ingredient, visual size cue, typical recipe) and the resulting number, following patterns like '[Source]'s [ingredient] is usually [preparation], putting [nutrient] around [amount].' or '[Object] looks about [size], so roughly [amount] total.' Only mention a restaurant or brand if it is visible in the image or given in the context. Without a label every value is estimated, so the explanation must never be empty: cover at least the portion size, calories and each macro. Leave it empty only when every value came from a label.
        """.trimIndent()
        if (!additionalInfo.isNullOrBlank()) {
            prompt += "\n\nContext: $additionalInfo"
        }
        return prompt
    }

    fun foodTextPrompt(description: String, canSearch: Boolean): String {
        val lookup = if (canSearch) {
            "search for its official nutrition facts (the brand's own site, its product label, or a reputable nutrition database) and copy the values exactly. Never estimate, round or \"correct\" a value you found. If sources differ, prefer the brand's own and the user's region."
        } else {
            "use its official published nutrition facts as you know them (the brand's label or website) rather than estimating from similar products."
        }
        val source = if (canSearch) "Values from C4's published nutrition facts for one 16 fl oz can." else "Values from C4's published nutrition facts for one 16 fl oz can, from memory (not looked up)."
        return """
            The user typed this to log something they ate or drank: "$description"

            First work out exactly what it is. Entries are often terse, lowercase, misspelled or shorthand, and usually name a brand plus a product or flavour: "c4 cereal killer" means the Cereal Killer flavour of the C4 energy drink, "big mac" means the McDonald's burger. Read the words as a brand and product name before reading them literally.

            If it is a packaged product or a restaurant/chain item, $lookup Use one serving as sold (one can, one bar, one menu item) unless the user gives a quantity or size (e.g. "2 cans", "large", "half"); then scale the published values to it.

            Only estimate when the food is generic or homemade, or no published facts exist; then estimate from typical recipes and portions. If the published facts leave a nutrient out (often fiber, saturated fat or sodium), estimate just that one for the serving. Don't return 0 just because a value isn't published; use 0 only when the food genuinely contains none.

            Reply with only one JSON object, no markdown and no other text, with these fields:
            food_item: the full name, with brand and flavour, e.g. "C4 Energy Cereal Killer".
            serving_size: the serving's weight in grams, e.g. "473g" (for drinks, 1 ml is about 1 g).
            calories (kcal), protein, carbs, fat, fiber, sugar, saturated_fat (all grams), sodium (milligrams): plain numbers.
            explanation: an array of brief plain-text sentences. If you used published facts, the first names the source and serving, e.g. "$source" Then add one point per value you estimated, naming the evidence and the resulting number. Never leave it empty.
        """.trimIndent()
    }

    fun summaryPrompt(dayReport: String, language: String, finishedDay: Boolean): String {
        val day = if (finishedDay) {
            "yesterday, a finished day (nothing is logged today yet). Talk about it in the past tense, and make the suggestions for today"
        } else "the user's day so far"
        val next = if (finishedDay) "today" else "tomorrow"
        return """
            You are a warm, encouraging nutrition coach inside a food tracking app. Using only the facts below about $day, summarise it as JSON.

            headline: one short sentence (under 15 words) capturing the day overall.
            points: one sentence per goal they went over or fell short of, naming the logged foods that caused it and roughly how much each contributed. Skip goals that are fine. Empty if every goal is on track.
            tomorrow: one or two concrete, gentle suggestions for doing better $next. If everything went well, one suggestion to keep it up.

            Tone: kind, reassuring and never judgemental or alarming. One day doesn't define progress, so frame misses as easy to adjust, not as failures. Talk to the user directly ("you"). Never give medical advice or mention weight loss unless the facts do.

            Plain text in every field: no markdown, no emoji. Give amounts as a number and unit, e.g. "300 kcal" or "12 g". Write in $language.

            Facts:
            $dayReport
        """.trimIndent()
    }

    /**
     * The nutrient reply's object schema, sent verbatim as Gemini's REST responseSchema. No
     * "additionalProperties": Gemini's Schema proto types that field as a nested Schema, not a
     * boolean, and a boolean there is a flat "Invalid JSON payload received" 400; OpenAI's
     * strict mode wants it, so the wrapper below adds it back. Every field is required and
     * non-null, so the model can't skip the explanation or leave unlisted nutrients out.
     */
    val NUTRIENT_SCHEMA: String = """
        {"type":"object",
        "properties":{
          "food_item":{"type":"string","description":"Name of the food"},
          "serving_size":{"type":"string","description":"Serving weight in grams, e.g. '150g'"},
          "calories":{"type":"number","description":"kcal"},
          "protein":{"type":"number","description":"grams"},
          "carbs":{"type":"number","description":"grams"},
          "fat":{"type":"number","description":"grams"},
          "fiber":{"type":"number","description":"grams"},
          "sugar":{"type":"number","description":"grams"},
          "saturated_fat":{"type":"number","description":"grams"},
          "sodium":{"type":"number","description":"milligrams"},
          "explanation":{"type":"array","description":"One point per estimated value","items":{"type":"string"}}
        },
        "required":["food_item","serving_size","calories","protein","carbs","fat","fiber","sugar","saturated_fat","sodium","explanation"]}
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
     * Anthropic has no JSON-schema mode, so the reply shape is demanded in the prompt instead and
     * parsed as tolerantly as Gemini's prose-wrapped answers.
     */
    const val ANTHROPIC_JSON_INSTRUCTION =
        " Reply with only one JSON object and nothing else, no markdown fences: " +
            "{\"food_item\": str, \"serving_size\": str, \"calories\": number, \"protein\": number, " +
            "\"carbs\": number, \"fat\": number, \"fiber\": number, \"sugar\": number, " +
            "\"saturated_fat\": number, \"sodium\": number, \"explanation\": [str]}."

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