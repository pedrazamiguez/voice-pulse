package com.voicepulse.conversation.infrastructure.ai;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.voicepulse.conversation.domain.statemachine.ConversationSession;
import com.voicepulse.conversation.infrastructure.ai.dto.ChatMessageDto;
import com.voicepulse.shared.model.CallId;
import java.time.Instant;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

@DisplayName("LlmPromptBuilder Unit Tests")
class LlmPromptBuilderTest {

    private LlmPromptBuilder promptBuilder;
    private CallId callId;
    private Instant now;

    @BeforeEach
    void setUp() {
        promptBuilder = new LlmPromptBuilder();
        callId = CallId.generate();
        now = Instant.parse("2026-12-07T10:00:00Z");
    }

    @Test
    @DisplayName("Builds system and current user message when session transcript is empty")
    void buildMessages_emptyTranscript_emitsSystemAndUser() {
        ConversationSession session = ConversationSession.start(callId, now);
        session.greet(now);

        List<ChatMessageDto> messages = promptBuilder.buildMessages(session, "My PNR is A8F9X2");

        assertThat(messages).hasSize(2);
        assertThat(messages.get(0).role()).isEqualTo("system");
        assertThat(messages.get(0).content()).contains("Current state: Greeting");
        assertThat(messages.get(1)).isEqualTo(ChatMessageDto.user("My PNR is A8F9X2"));
    }

    @Test
    @DisplayName("Includes chronological BOT and CALLER transcript turns before current utterance")
    void buildMessages_withPriorTurns_mapsSpeakersChronologically() {
        ConversationSession session = ConversationSession.start(callId, now);
        session.greet(now);
        session.recordBotUtterance("Welcome to SkyWay. Please share your PNR.", now.plusSeconds(1));
        session.recordCallerUtterance("My flight was cancelled.", now.plusSeconds(2));
        session.recordBotUtterance("Please spell your six-character PNR.", now.plusSeconds(3));

        List<ChatMessageDto> messages =
                promptBuilder.buildMessages(session, "Alpha 8 Foxtrot 9 X ray 2");

        assertThat(messages)
                .extracting(ChatMessageDto::role)
                .containsExactly("system", "assistant", "user", "assistant", "user");
        assertThat(messages.get(1))
                .isEqualTo(ChatMessageDto.assistant("Welcome to SkyWay. Please share your PNR."));
        assertThat(messages.get(2)).isEqualTo(ChatMessageDto.user("My flight was cancelled."));
        assertThat(messages.get(3))
                .isEqualTo(ChatMessageDto.assistant("Please spell your six-character PNR."));
        assertThat(messages.get(4)).isEqualTo(ChatMessageDto.user("Alpha 8 Foxtrot 9 X ray 2"));
    }

    @Test
    @DisplayName("Deduplicates trailing CALLER transcript turn matching current trimmed utterance")
    void buildMessages_trailingCallerTurnMatchesUtterance_deduplicatesCurrentTurn() {
        ConversationSession session = ConversationSession.start(callId, now);
        session.greet(now);
        session.recordBotUtterance("Please state your booking reference.", now.plusSeconds(1));
        session.recordCallerUtterance("  Alpha 8 Foxtrot 9 X ray 2  ", now.plusSeconds(2));

        List<ChatMessageDto> messages =
                promptBuilder.buildMessages(session, "Alpha 8 Foxtrot 9 X ray 2");

        assertThat(messages)
                .extracting(ChatMessageDto::role)
                .containsExactly("system", "assistant", "user");
        assertThat(messages.get(1))
                .isEqualTo(ChatMessageDto.assistant("Please state your booking reference."));
        assertThat(messages.get(2)).isEqualTo(ChatMessageDto.user("Alpha 8 Foxtrot 9 X ray 2"));
    }

    @Test
    @DisplayName("Does not deduplicate trailing CALLER turn when text differs from utterance")
    void buildMessages_trailingCallerTurnDiffers_keepsPriorTurnAndCurrentUtterance() {
        ConversationSession session = ConversationSession.start(callId, now);
        session.greet(now);
        session.recordCallerUtterance("First utterance", now.plusSeconds(1));

        List<ChatMessageDto> messages = promptBuilder.buildMessages(session, "Second utterance");

        assertThat(messages)
                .extracting(ChatMessageDto::role)
                .containsExactly("system", "user", "user");
        assertThat(messages.get(1)).isEqualTo(ChatMessageDto.user("First utterance"));
        assertThat(messages.get(2)).isEqualTo(ChatMessageDto.user("Second utterance"));
    }

    @Test
    @DisplayName("Truncates history sliding window to MAX_HISTORY_TURNS most recent prior turns")
    void buildMessages_exceedingMaxHistoryTurns_truncatesOldestTurns() {
        ConversationSession session = ConversationSession.start(callId, now);
        session.greet(now);
        for (int i = 1; i <= 16; i++) {
            if (i % 2 == 1) {
                session.recordBotUtterance("Bot turn " + i, now.plusSeconds(i));
            } else {
                session.recordCallerUtterance("Caller turn " + i, now.plusSeconds(i));
            }
        }
        session.recordCallerUtterance("Current caller utterance", now.plusSeconds(20));

        List<ChatMessageDto> messages =
                promptBuilder.buildMessages(session, "Current caller utterance");

        // 1 system + 12 most recent prior turns (turns 5..16) + 1 current user utterance = 14
        assertThat(messages).hasSize(1 + LlmPromptBuilder.MAX_HISTORY_TURNS + 1);
        assertThat(messages.get(0).role()).isEqualTo("system");
        assertThat(messages.get(1)).isEqualTo(ChatMessageDto.assistant("Bot turn 5"));
        assertThat(messages.get(12)).isEqualTo(ChatMessageDto.user("Caller turn 16"));
        assertThat(messages.get(13)).isEqualTo(ChatMessageDto.user("Current caller utterance"));
    }

    @Test
    @DisplayName("Throws NullPointerException on null arguments")
    void buildMessages_nullArguments_throwsNullPointerException() {
        ConversationSession session = ConversationSession.start(callId, now);

        assertThatThrownBy(() -> promptBuilder.buildMessages(null, "hello"))
                .isInstanceOf(NullPointerException.class)
                .hasMessageContaining("session");
        assertThatThrownBy(() -> promptBuilder.buildMessages(session, null))
                .isInstanceOf(NullPointerException.class)
                .hasMessageContaining("utterance");
    }
}
