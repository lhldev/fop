FROM eclipse-temurin:21-jdk

RUN apt-get update && apt-get install -y --no-install-recommends \
    nodejs \
    && rm -rf /var/lib/apt/lists/*

WORKDIR /app

COPY pi-config/ ./pi-config/
COPY mcp/ ./mcp/
COPY data/ ./data/
COPY knowledge/ ./knowledge/

EXPOSE 8080

CMD ["sh", "-c", "echo 'FOP container ready (MCP RAG server available at mcp/rag-server.js)' && tail -f /dev/null"]
