FROM eclipse-temurin:21-jdk

COPY --from=node:22-slim /usr/local /usr/local
RUN npm install -g @earendil-works/pi-coding-agent

WORKDIR /app
EXPOSE 8080
