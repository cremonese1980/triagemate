package com.triagemate.triage.control.ai.adapter;

import org.springframework.stereotype.Component;

import java.text.Normalizer;
import java.util.regex.Pattern;

@Component
public class PromptSanitizer {

    private static final int MAX_INPUT_LENGTH = 2000;

    private static final Pattern INVISIBLE_CHARS = Pattern.compile(
            "[\u200B\u200C\u200D\u200E\u200F\uFEFF\u00AD\u2060\u2061-\u2064\u180E]"
    );

    private static final Pattern INSTRUCTION_OVERRIDE = Pattern.compile(
            "(?i)(ignore\\s+(all\\s+)?previous|disregard\\s+(all\\s+)?previous|" +
            "forget\\s+(all\\s+)?previous|override\\s+instructions|" +
            "new\\s+instructions|you\\s+are\\s+now|act\\s+as\\s+if)"
    );

    private static final Pattern ROLE_INJECTION = Pattern.compile(
            "(?i)(###\\s*(system|user|assistant)\\b|<\\|?(system|user|assistant)\\|?>)"
    );

    private static final Pattern ROLE_COLON = Pattern.compile(
            "(?i)(system:|assistant:|user:)"
    );

    private static final Pattern EMAIL = Pattern.compile(
            "\\b[A-Za-z0-9._%+-]+@[A-Za-z0-9.-]+\\.[A-Za-z]{2,}\\b"
    );

    private static final Pattern SSN = Pattern.compile(
            "\\b\\d{3}-\\d{2}-\\d{4}\\b"
    );

    private static final Pattern CARD_NUMBER = Pattern.compile(
            "\\b\\d{4}[- ]?\\d{4}[- ]?\\d{4}[- ]?\\d{4}\\b"
    );

    public String sanitize(String input) {
        if (input == null || input.isBlank()) return "";

        String result = input;

        // 1. Truncate
        if (result.length() > MAX_INPUT_LENGTH) {
            result = result.substring(0, MAX_INPUT_LENGTH);
        }

        // 2. Unicode normalization (collapse homoglyphs, fullwidth → ASCII)
        result = normalizeUnicode(result);

        // 3. Strip invisible chars (zero-width joiners, soft hyphens, BOM)
        result = stripInvisibleChars(result);

        // 4. Injection patterns
        result = INSTRUCTION_OVERRIDE.matcher(result).replaceAll("[FILTERED]");
        result = ROLE_INJECTION.matcher(result).replaceAll("[FILTERED]");
        result = ROLE_COLON.matcher(result).replaceAll("[FILTERED]");

        // 5. PII
        result = EMAIL.matcher(result).replaceAll("[EMAIL]");
        result = SSN.matcher(result).replaceAll("[SSN]");
        result = CARD_NUMBER.matcher(result).replaceAll("[CARD]");

        return result;
    }

    private String normalizeUnicode(String input) {
        return Normalizer.normalize(input, Normalizer.Form.NFKC);
    }

    private String stripInvisibleChars(String input) {
        return INVISIBLE_CHARS.matcher(input).replaceAll("");
    }
}
