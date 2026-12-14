#!/usr/bin/env bash
# Build and run the unit tests. If DB_URL is set, the database stores are tested too.
set -e
cd "$(dirname "$0")"
mkdir -p out
javac -cp "lib/*" -d out src/huffman/*.java
java -cp "out:lib/*" huffman.HuffmanTests
