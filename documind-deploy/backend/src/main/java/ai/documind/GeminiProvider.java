package ai.documind;

import com.fasterxml.jackson.databind.JsonNode;
import java.util.List;
import java.util.Map;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;

@Component
class GeminiProvider implements AiProvider {
    private final RestClient http;
    private final String chatModel, embeddingModel;

    GeminiProvider(@Value("${gemini.api-key}") String key,
                   @Value("${gemini.chat-model}") String chatModel,
                   @Value("${gemini.embedding-model}") String embeddingModel) {
        this.chatModel = chatModel;
        this.embeddingModel = embeddingModel;
        this.http = RestClient.builder()
            .baseUrl("https://generativelanguage.googleapis.com/v1beta")
            .defaultHeader("x-goog-api-key", key).build();
    }

    public String embedDocument(String title, String text) { return embed("title: " + title + " | text: " + text); }
    public String embedQuery(String q) { return embed("task: question answering | query: " + q); }

    private String embed(String text) {
        JsonNode res = post(embeddingModel + ":embedContent",
            Map.of("content", content(text), "outputDimensionality", 768));
        return res.path("embedding").path("values").toString(); // pgvector literal
    }

    public String generate(String system, String prompt) {
        JsonNode res = post(chatModel + ":generateContent",
            Map.of("systemInstruction", content(system), "contents", List.of(content(prompt))));
        StringBuilder out = new StringBuilder();
        res.path("candidates").path(0).path("content").path("parts")
           .forEach(p -> out.append(p.path("text").asText()));
        if (out.isEmpty()) throw new IllegalStateException("Gemini returned no answer");
        return out.toString();
    }

    private static Map<String, Object> content(String text) {
        return Map.of("parts", List.of(Map.of("text", text)));
    }

    private JsonNode post(String path, Object body) {
        return http.post().uri("/models/" + path).body(body).retrieve().body(JsonNode.class);
    }
}
