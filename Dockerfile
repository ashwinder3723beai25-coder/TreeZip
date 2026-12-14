FROM eclipse-temurin:17-jdk
WORKDIR /app
COPY . .
RUN mkdir -p out && javac -cp "lib/*" -d out src/huffman/*.java
CMD ["sh", "-c", "java -cp 'out:lib/*' huffman.Server ${PORT:-8000}"]