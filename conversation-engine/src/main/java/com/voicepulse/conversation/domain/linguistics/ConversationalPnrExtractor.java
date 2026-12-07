package com.voicepulse.conversation.domain.linguistics;

import com.voicepulse.shared.model.Pnr;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * Pure domain collaborator extracting a unique 6-character {@link Pnr} from noisy conversational
 * telephony speech transcripts without breaking strict invalid-sequence safeguards.
 */
final class ConversationalPnrExtractor {

    private static final int PNR_LENGTH = 6;
    private static final Pattern APOSTROPHE_PATTERN = Pattern.compile("['’]");
    private static final Pattern XRAY_PATTERN = Pattern.compile("(?i)\\bx[\\s\\-]+ray\\b");
    private static final Pattern PUNCTUATION_CLEANER = Pattern.compile("[,;\\.!\\?:\"\\(\\)]");
    private static final Pattern TOKEN_DELIMITERS = Pattern.compile("[\\s\\-]+");
    private static final Pattern DIGIT_BEARING_PNR_PATTERN =
            Pattern.compile("^(?=.*[0-9])[A-Z0-9]{6}$");
    private static final Set<String> HESITATION_TOKENS = Set.of("UH", "UM");

    private ConversationalPnrExtractor() {
        // Pure domain collaborator
    }

    static Optional<Pnr> extract(String transcribedText) {
        if (transcribedText == null || transcribedText.isBlank()) {
            return Optional.empty();
        }

        List<String> tokens = tokenize(transcribedText);
        if (tokens.isEmpty()) {
            return Optional.empty();
        }

        Set<String> phoneticMatches = extractPhoneticRuns(tokens);
        if (phoneticMatches.size() == 1) {
            return Optional.of(new Pnr(phoneticMatches.iterator().next()));
        }
        if (phoneticMatches.size() > 1) {
            return Optional.empty();
        }

        return extractUniqueDigitBearingToken(tokens);
    }

    private static List<String> tokenize(String transcribedText) {
        String withoutApostrophes = APOSTROPHE_PATTERN.matcher(transcribedText).replaceAll("");
        String normalizedXray = XRAY_PATTERN.matcher(withoutApostrophes).replaceAll("xray");
        String cleaned = PUNCTUATION_CLEANER.matcher(normalizedXray).replaceAll(" ").trim();
        if (cleaned.isEmpty()) {
            return List.of();
        }

        String[] rawTokens = TOKEN_DELIMITERS.split(cleaned);
        List<String> tokens = new ArrayList<>(rawTokens.length);
        for (String rawToken : rawTokens) {
            if (rawToken != null && !rawToken.isBlank()) {
                tokens.add(rawToken.trim().toUpperCase(Locale.ROOT));
            }
        }
        return tokens;
    }

    private static Set<String> extractPhoneticRuns(List<String> tokens) {
        Set<String> matches = new LinkedHashSet<>();
        StringBuilder run = new StringBuilder(PNR_LENGTH);

        for (String token : tokens) {
            if (HESITATION_TOKENS.contains(token)) {
                continue;
            }
            Optional<Character> ch = NatoPhoneticAlphabet.fromPhonetic(token);
            if (ch.isPresent()) {
                run.append(ch.get());
            } else {
                flushRunIfExactLength(run, matches);
            }
        }
        flushRunIfExactLength(run, matches);
        return matches;
    }

    private static void flushRunIfExactLength(StringBuilder run, Set<String> matches) {
        if (run.length() == PNR_LENGTH) {
            matches.add(run.toString());
        }
        run.setLength(0);
    }

    private static Optional<Pnr> extractUniqueDigitBearingToken(List<String> tokens) {
        Set<String> matches = new LinkedHashSet<>();
        for (String token : tokens) {
            if (DIGIT_BEARING_PNR_PATTERN.matcher(token).matches()) {
                matches.add(token);
            }
        }
        if (matches.size() == 1) {
            return Optional.of(new Pnr(matches.iterator().next()));
        }
        return Optional.empty();
    }
}
