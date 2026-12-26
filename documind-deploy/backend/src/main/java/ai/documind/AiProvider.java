package ai.documind;

/** Swap LLM or embedding vendors by implementing this. */
public interface AiProvider {
    String embedDocument(String title, String text);
    String embedQuery(String question);
    String generate(String system, String prompt);
}
