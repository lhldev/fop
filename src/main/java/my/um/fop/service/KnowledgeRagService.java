package my.um.fop.service;

import my.um.fop.util.Json;

/**
 * Java backend RAG service surface for Malaysian finance knowledge retrieval.
 * Returns "unimplemented" while mcp/rag-server.js serves as the reference MCP RAG implementation.
 */
public class KnowledgeRagService {
    public static final String UNIMPLEMENTED = "unimplemented";

    public String searchKnowledge(String query, int limit) {
        return searchKnowledge(query, limit, null);
    }

    public String searchKnowledge(String query, int limit, String sourceFilter) {
        int normalizedLimit = limit <= 0 ? 5 : (limit > 20 ? 20 : limit);
        String safeQuery = query == null ? "" : query;

        StringBuilder sb = new StringBuilder(256);
        sb.append("{");
        sb.append("\"status\":").append(Json.quote(UNIMPLEMENTED)).append(",");
        sb.append("\"service\":\"KnowledgeRagService\",");
        sb.append("\"implemented\":false,");
        sb.append("\"message\":").append(Json.quote(UNIMPLEMENTED)).append(",");
        sb.append("\"query\":").append(Json.quote(safeQuery)).append(",");
        sb.append("\"limit\":").append(normalizedLimit).append(",");
        sb.append("\"sourceFilter\":").append(Json.quote(sourceFilter)).append(",");
        sb.append("\"results\":[],");
        sb.append("\"citations\":[],");
        sb.append("\"citationCount\":0");
        sb.append("}");
        return sb.toString();
    }

    public String getDocument(String filename, String section) {
        String safeFilename = filename == null ? "" : filename;

        StringBuilder sb = new StringBuilder(256);
        sb.append("{");
        sb.append("\"status\":").append(Json.quote(UNIMPLEMENTED)).append(",");
        sb.append("\"service\":\"KnowledgeRagService\",");
        sb.append("\"implemented\":false,");
        sb.append("\"message\":").append(Json.quote(UNIMPLEMENTED)).append(",");
        sb.append("\"filename\":").append(Json.quote(safeFilename)).append(",");
        sb.append("\"document\":").append(Json.quote(safeFilename)).append(",");
        sb.append("\"section\":").append(Json.quote(section)).append(",");
        sb.append("\"found\":false,");
        sb.append("\"content\":null");
        sb.append("}");
        return sb.toString();
    }

    public String getFallbackAnswer(String prompt) {
        return UNIMPLEMENTED;
    }

    public String[] getFallbackCitations(String prompt) {
        return new String[0];
    }
}
