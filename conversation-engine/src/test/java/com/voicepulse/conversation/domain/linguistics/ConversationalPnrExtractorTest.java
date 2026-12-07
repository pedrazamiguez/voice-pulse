package com.voicepulse.conversation.domain.linguistics;

import static org.assertj.core.api.Assertions.assertThat;

import com.voicepulse.shared.model.Pnr;
import java.util.Optional;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

@DisplayName("ConversationalPnrExtractor Domain Tests")
class ConversationalPnrExtractorTest {

    @Nested
    @DisplayName("Carrier Phrases & Whisper X-Ray Tolerance")
    class CarrierPhraseTests {

        @Test
        void extractsPhoneticPnrFromConversationalGreetingAndCarrierPhrase() {
            Optional<Pnr> result =
                    ConversationalPnrExtractor.extract(
                            "Hello, my booking reference is Alpha 8 Foxtrot 9 X ray 2");
            assertThat(result).contains(new Pnr("A8F9X2"));
        }

        @Test
        void extractsPhoneticPnrWithUnlistedLeadInWordsAndSplitXray() {
            Optional<Pnr> result =
                    ConversationalPnrExtractor.extract(
                            "Actually, my number is Alpha 8 Foxtrot 9 X ray 2");
            assertThat(result).contains(new Pnr("A8F9X2"));
        }

        @Test
        void extractsPhoneticPnrWithExtraWhitespaceBetweenXAndRay() {
            Optional<Pnr> result =
                    ConversationalPnrExtractor.extract("Juliet 7 Delta Foxtrot 9 x  ray");
            assertThat(result).contains(new Pnr("J7DF9X"));
        }

        @Test
        void extractsDirectDigitBearingPnrFromCarrierPhrase() {
            Optional<Pnr> result =
                    ConversationalPnrExtractor.extract("My booking reference is A8F9X2.");
            assertThat(result).contains(new Pnr("A8F9X2"));
        }
    }

    @Nested
    @DisplayName("Intra-Sequence Hesitations & Repetition Handling")
    class HesitationAndRepetitionTests {

        @Test
        void bridgesVocalHesitationsInsidePhoneticRun() {
            Optional<Pnr> result =
                    ConversationalPnrExtractor.extract("Uh, Alpha 8, um, Foxtrot 9, uh, X ray 2");
            assertThat(result).contains(new Pnr("A8F9X2"));
        }

        @Test
        void returnsSingleMatchWhenIdenticalPhoneticPnrIsRepeated() {
            Optional<Pnr> result =
                    ConversationalPnrExtractor.extract(
                            "Alpha 8 Foxtrot 9 X ray 2, yes Alpha 8 Foxtrot 9 X ray 2");
            assertThat(result).contains(new Pnr("A8F9X2"));
        }

        @Test
        void returnsSingleMatchWhenIdenticalDirectPnrIsRepeated() {
            Optional<Pnr> result =
                    ConversationalPnrExtractor.extract(
                            "My code is A8F9X2, let me repeat that, A8F9X2.");
            assertThat(result).contains(new Pnr("A8F9X2"));
        }

        @Test
        void returnsEmptyWhenMultipleDistinctPhoneticPnrsAppear() {
            Optional<Pnr> result =
                    ConversationalPnrExtractor.extract(
                            "Is it Alpha 8 Foxtrot 9 X ray 2 or Bravo 1 Charlie 2 Delta 3?");
            assertThat(result).isEmpty();
        }

        @Test
        void returnsEmptyWhenMultipleDistinctDirectPnrsAppear() {
            Optional<Pnr> result = ConversationalPnrExtractor.extract("Could be A8F9X2 or B1C2D3.");
            assertThat(result).isEmpty();
        }
    }

    @Nested
    @DisplayName("False-Positive Rejection & Strict Invalid Input Handling")
    class RejectionTests {

        @ParameterizedTest
        @ValueSource(
                strings = {
                    "Check my flight please",
                    "My ticket was booked yesterday",
                    "Please cancel my flight",
                    "I need a refund for my ticket",
                    "ABCDEF"
                })
        void rejectsSixLetterEnglishWordsAndDigitlessDirectTokens(String utterance) {
            assertThat(ConversationalPnrExtractor.extract(utterance)).isEmpty();
        }

        @ParameterizedTest
        @ValueSource(
                strings = {
                    "Alpha Bravo Charlie",
                    "Alpha Bravo Charlie Delta Echo Foxtrot Golf",
                    "Alpha Bravo Foxtrot Pineapple Delta Echo",
                    "Alpha Bravo Charlie uh Delta Echo Foxtrot Golf"
                })
        void rejectsIncompleteExcessAndInterruptedSequences(String utterance) {
            assertThat(ConversationalPnrExtractor.extract(utterance)).isEmpty();
        }

        @Test
        void rejectsNullAndBlankInputs() {
            assertThat(ConversationalPnrExtractor.extract(null)).isEmpty();
            assertThat(ConversationalPnrExtractor.extract("")).isEmpty();
            assertThat(ConversationalPnrExtractor.extract("   ")).isEmpty();
        }
    }
}
