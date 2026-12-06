package com.voicepulse.routing;

import static com.github.tomakehurst.wiremock.client.WireMock.aResponse;
import static com.github.tomakehurst.wiremock.client.WireMock.containing;
import static com.github.tomakehurst.wiremock.client.WireMock.equalTo;
import static com.github.tomakehurst.wiremock.client.WireMock.equalToJson;
import static com.github.tomakehurst.wiremock.client.WireMock.matchingJsonPath;
import static com.github.tomakehurst.wiremock.client.WireMock.post;
import static com.github.tomakehurst.wiremock.client.WireMock.postRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.urlEqualTo;
import static com.github.tomakehurst.wiremock.core.WireMockConfiguration.wireMockConfig;
import static com.github.tomakehurst.wiremock.stubbing.Scenario.STARTED;

import com.github.tomakehurst.wiremock.WireMockServer;
import com.github.tomakehurst.wiremock.verification.LoggedRequest;
import com.voicepulse.shared.model.CallId;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.List;

/**
 * Top-level WireMock orchestrator and synthetic 16 kHz Mono PCM factory for {@link
 * EndToEndLiveVoicePipelineIntegrationTest}.
 */
final class LiveVoicePipelineWireMockStubs implements AutoCloseable {

    static final int SAMPLE_RATE_HZ = 16000;
    static final int FRAME_DURATION_MS = 20;
    static final int FRAME_SAMPLES = SAMPLE_RATE_HZ * FRAME_DURATION_MS / 1000;
    static final int PCM_FRAME_BYTES = FRAME_SAMPLES * 2;
    static final int CALLER_BRIDGE_TAG = 1;
    static final int OPERATOR_BRIDGE_TAG = 2;
    static final int STALE_BOT_TAG = 100;

    private static final String SAMPLE_TICKET_ID = "99214000-78d1-47fa-bf87-9bc40efb8911";
    private static final String GOLD_SKILL_GROUP = "DISRUPTION_DESK_GOLD";
    private static final String STT_SCENARIO = "live-voice-stt";
    private static final String LLM_SCENARIO = "live-voice-llm";

    private final WireMockServer aiVoiceServer;
    private final WireMockServer mcpServer;

    LiveVoicePipelineWireMockStubs() {
        this.aiVoiceServer = new WireMockServer(wireMockConfig().dynamicPort());
        this.mcpServer = new WireMockServer(wireMockConfig().dynamicPort());
    }

    void start() {
        aiVoiceServer.start();
        mcpServer.start();
    }

    void configureDefaultScenario() {
        aiVoiceServer.resetAll();
        mcpServer.resetAll();

        stubTtsSynthesis();
        stubSttTurns();
        stubLlmTurns();
        stubCrmLookup();
        stubTicketFinalize();
        stubRoutingTransfer();
    }

    String aiBaseUrl() {
        return aiVoiceServer.baseUrl();
    }

    String mcpBaseUrl() {
        return mcpServer.baseUrl();
    }

    List<LoggedRequest> findSttRequests() {
        return aiVoiceServer.findAll(postRequestedFor(urlEqualTo("/v1/audio/transcriptions")));
    }

    void verifyTtsCalledAtLeast(int minCalls) {
        int actual = aiVoiceServer.findAll(postRequestedFor(urlEqualTo("/v1/audio/speech"))).size();
        if (actual < minCalls) {
            throw new AssertionError(
                    "Expected at least " + minCalls + " TTS calls, but found " + actual);
        }
    }

    void verifySttCalled(int expectedCalls) {
        aiVoiceServer.verify(
                expectedCalls, postRequestedFor(urlEqualTo("/v1/audio/transcriptions")));
    }

    void verifyCrmLookupCalled(String pnr) {
        mcpServer.verify(
                1,
                postRequestedFor(urlEqualTo("/tools/lookup_customer"))
                        .withHeader("Content-Type", equalTo("application/json"))
                        .withRequestBody(equalToJson("{\"pnr\":\"" + pnr + "\"}")));
    }

    void verifyTicketFinalized(String pnr) {
        mcpServer.verify(
                1,
                postRequestedFor(urlEqualTo("/tools/finalize_ticket"))
                        .withHeader("Content-Type", equalTo("application/json"))
                        .withRequestBody(matchingJsonPath("$.pnr", equalTo(pnr)))
                        .withRequestBody(
                                matchingJsonPath("$.category", equalTo("HOTEL_ACCOMMODATION")))
                        .withRequestBody(matchingJsonPath("$.priority", equalTo("HIGH"))));
    }

    void verifyRoutingTransferred(CallId callId, String department) {
        mcpServer.verify(
                1,
                postRequestedFor(urlEqualTo("/tools/transfer_to_human_operator"))
                        .withHeader("Content-Type", equalTo("application/json"))
                        .withRequestBody(matchingJsonPath("$.call_id", equalTo(callId.toString())))
                        .withRequestBody(matchingJsonPath("$.department", equalTo(department))));
    }

    @Override
    public void close() {
        aiVoiceServer.stop();
        mcpServer.stop();
    }

    static byte[] generateSpeechBurstFrame(short peakAmplitude) {
        byte[] bytes = new byte[PCM_FRAME_BYTES];
        ByteBuffer buffer = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN);
        for (int i = 0; i < FRAME_SAMPLES; i++) {
            double t = (double) i / SAMPLE_RATE_HZ;
            double wave =
                    (0.5 * Math.sin(2.0 * Math.PI * 200.0 * t))
                            + (0.3 * Math.sin(2.0 * Math.PI * 400.0 * t))
                            + (0.15 * Math.sin(2.0 * Math.PI * 800.0 * t))
                            + (0.05 * Math.sin(2.0 * Math.PI * 1200.0 * t));
            buffer.putShort((short) Math.round(peakAmplitude * wave));
        }
        return bytes;
    }

    static byte[] generateSilenceFrame() {
        return new byte[PCM_FRAME_BYTES];
    }

    static byte[] generateBotTtsPcm3Frames() {
        int totalSamples = FRAME_SAMPLES * 3;
        byte[] bytes = new byte[totalSamples * 2];
        ByteBuffer buffer = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN);
        for (int i = 0; i < totalSamples; i++) {
            double t = (double) i / SAMPLE_RATE_HZ;
            short sample = (short) Math.round(6000.0 * Math.sin(2.0 * Math.PI * 440.0 * t));
            buffer.putShort(sample);
        }
        return bytes;
    }

    static byte[] encodeTaggedFrame(int tag, int seq) {
        byte[] bytes = new byte[PCM_FRAME_BYTES];
        ByteBuffer buf = ByteBuffer.wrap(bytes);
        buf.putInt(0, tag);
        buf.putInt(8, seq);
        return bytes;
    }

    private void stubTtsSynthesis() {
        aiVoiceServer.stubFor(
                post(urlEqualTo("/v1/audio/speech"))
                        .willReturn(
                                aResponse()
                                        .withStatus(200)
                                        .withHeader("Content-Type", "application/octet-stream")
                                        .withBody(generateBotTtsPcm3Frames())));
    }

    private void stubSttTurns() {
        aiVoiceServer.stubFor(
                post(urlEqualTo("/v1/audio/transcriptions"))
                        .inScenario(STT_SCENARIO)
                        .whenScenarioStateIs(STARTED)
                        .willReturn(
                                aResponse()
                                        .withStatus(200)
                                        .withHeader("Content-Type", "application/json")
                                        .withBody("{\"text\": \"Alpha 8 Foxtrot 9 Xray 2\"}"))
                        .willSetStateTo("stt-turn-2"));

        aiVoiceServer.stubFor(
                post(urlEqualTo("/v1/audio/transcriptions"))
                        .inScenario(STT_SCENARIO)
                        .whenScenarioStateIs("stt-turn-2")
                        .willReturn(
                                aResponse()
                                        .withStatus(200)
                                        .withHeader("Content-Type", "application/json")
                                        .withBody("{\"text\": \"Yes, that is correct.\"}"))
                        .willSetStateTo("stt-turn-3"));

        aiVoiceServer.stubFor(
                post(urlEqualTo("/v1/audio/transcriptions"))
                        .inScenario(STT_SCENARIO)
                        .whenScenarioStateIs("stt-turn-3")
                        .willReturn(
                                aResponse()
                                        .withStatus(200)
                                        .withHeader("Content-Type", "application/json")
                                        .withBody(
                                                "{\"text\": \"I need a hotel room and the next"
                                                        + " available flight.\"}"))
                        .willSetStateTo("stt-done"));
    }

    private void stubLlmTurns() {
        aiVoiceServer.stubFor(
                post(urlEqualTo("/v1/chat/completions"))
                        .inScenario(LLM_SCENARIO)
                        .whenScenarioStateIs(STARTED)
                        .willReturn(
                                aResponse()
                                        .withStatus(200)
                                        .withHeader("Content-Type", "application/json")
                                        .withBody(
                                                """
{
  "id": "chatcmpl-1",
  "choices": [{
    "index": 0,
    "message": {
      "role": "assistant",
      "content": "I heard Alpha-8-Foxtrot-9-Xray-2. Is that correct?"
    },
    "finish_reason": "stop"
  }]
}
"""))
                        .willSetStateTo("awaiting-confirm"));

        aiVoiceServer.stubFor(
                post(urlEqualTo("/v1/chat/completions"))
                        .inScenario(LLM_SCENARIO)
                        .whenScenarioStateIs("awaiting-confirm")
                        .willReturn(
                                aResponse()
                                        .withStatus(200)
                                        .withHeader("Content-Type", "application/json")
                                        .withBody(
                                                """
                                                {
                                                  "id": "chatcmpl-2",
                                                  "choices": [{
                                                    "index": 0,
                                                    "message": {
                                                      "role": "assistant",
                                                      "content": null,
                                                      "tool_calls": [{
                                                        "id": "call_lookup_1",
                                                        "type": "function",
                                                        "function": {
                                                          "name": "lookup_customer",
                                                          "arguments": "{\\"pnr\\":\\"A8F9X2\\"}"
                                                        }
                                                      }]
                                                    },
                                                    "finish_reason": "tool_calls"
                                                  }]
                                                }
                                                """))
                        .willSetStateTo("after-lookup"));

        aiVoiceServer.stubFor(
                post(urlEqualTo("/v1/chat/completions"))
                        .inScenario(LLM_SCENARIO)
                        .whenScenarioStateIs("after-lookup")
                        .withRequestBody(containing("call_lookup_1"))
                        .willReturn(
                                aResponse()
                                        .withStatus(200)
                                        .withHeader("Content-Type", "application/json")
                                        .withBody(
                                                """
{
  "id": "chatcmpl-3",
  "choices": [{
    "index": 0,
    "message": {
      "role": "assistant",
      "content": "Flight SW-104 is cancelled due to weather. Do you need a hotel or rebooking?"
    },
    "finish_reason": "stop"
  }]
}
"""))
                        .willSetStateTo("awaiting-triage"));

        aiVoiceServer.stubFor(
                post(urlEqualTo("/v1/chat/completions"))
                        .inScenario(LLM_SCENARIO)
                        .whenScenarioStateIs("awaiting-triage")
                        .willReturn(
                                aResponse()
                                        .withStatus(200)
                                        .withHeader("Content-Type", "application/json")
                                        .withBody(
                                                """
{
  "id": "chatcmpl-4",
  "choices": [{
    "index": 0,
    "message": {
      "role": "assistant",
      "content": null,
      "tool_calls": [
        {
          "id": "call_finalize_1",
          "type": "function",
          "function": {
            "name": "finalize_ticket",
            "arguments": "{\\"rebookingPreference\\":\\"NEXT_AVAILABLE\\",\\"hotelRequired\\":true,\\"specialAssistance\\":false}"
          }
        },
        {
          "id": "call_transfer_1",
          "type": "function",
          "function": {
            "name": "transfer_to_human_operator",
            "arguments": "{\\"department\\":\\"DISRUPTION_DESK_GOLD\\"}"
          }
        }
      ]
    },
    "finish_reason": "tool_calls"
  }]
}
"""))
                        .willSetStateTo("after-finalize"));

        aiVoiceServer.stubFor(
                post(urlEqualTo("/v1/chat/completions"))
                        .inScenario(LLM_SCENARIO)
                        .whenScenarioStateIs("after-finalize")
                        .withRequestBody(containing("call_finalize_1"))
                        .willReturn(
                                aResponse()
                                        .withStatus(200)
                                        .withHeader("Content-Type", "application/json")
                                        .withBody(
                                                """
{
  "id": "chatcmpl-5",
  "choices": [{
    "index": 0,
    "message": {
      "role": "assistant",
      "content": "Transferring you to a SkyWay specialist with your hotel and rebooking ticket now."
    },
    "finish_reason": "stop"
  }]
}
"""))
                        .willSetStateTo("done"));
    }

    private void stubCrmLookup() {
        mcpServer.stubFor(
                post(urlEqualTo("/tools/lookup_customer"))
                        .withRequestBody(equalToJson("{\"pnr\":\"A8F9X2\"}"))
                        .willReturn(
                                aResponse()
                                        .withStatus(200)
                                        .withHeader("Content-Type", "application/json")
                                        .withBody(
                                                """
                                                {
                                                  "pnr": "A8F9X2",
                                                  "customer_name": "Andres",
                                                  "frequent_flyer_tier": "Gold",
                                                  "active_itinerary": {
                                                    "flight_number": "SW-104",
                                                    "origin": "CTU",
                                                    "destination": "MAD",
                                                    "status": "CANCELED_WEATHER",
                                                    "original_departure": "2026-11-01T01:45:00Z"
                                                  }
                                                }
                                                """)));
    }

    private void stubTicketFinalize() {
        mcpServer.stubFor(
                post(urlEqualTo("/tools/finalize_ticket"))
                        .willReturn(
                                aResponse()
                                        .withStatus(200)
                                        .withHeader("Content-Type", "application/json")
                                        .withBody(
                                                """
                                                {
                                                  "ticket_id": "%s",
                                                  "pnr": "A8F9X2",
                                                  "category": "HOTEL_ACCOMMODATION",
                                                  "priority": "HIGH",
                                                  "status": "PENDING_HANDOFF",
                                                  "submitted_at": "2026-11-11T09:05:00Z"
                                                }
                                                """
                                                        .formatted(SAMPLE_TICKET_ID))));
    }

    private void stubRoutingTransfer() {
        mcpServer.stubFor(
                post(urlEqualTo("/tools/transfer_to_human_operator"))
                        .willReturn(
                                aResponse()
                                        .withStatus(200)
                                        .withHeader("Content-Type", "application/json")
                                        .withBody(
                                                """
                                                {
                                                  "department": "%s",
                                                  "status": "QUEUED",
                                                  "estimated_wait_seconds": 30,
                                                  "queue_position": 1
                                                }
                                                """
                                                        .formatted(GOLD_SKILL_GROUP))));
    }
}
