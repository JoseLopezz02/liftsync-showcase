FROM eclipse-temurin:21.0.13.1_2-jre

RUN apt-get update \
    && apt-get install -y --no-install-recommends ffmpeg \
    && rm -rf /var/lib/apt/lists/*

WORKDIR /app
CMD ["java", "-jar", "backend.jar"]
