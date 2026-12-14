#!/usr/bin/env bash
# Build and run the Huffman compressor.  Usage: ./run.sh [port]
# Database: set DB_URL / DB_USER / DB_PASS (or edit config.properties). Without them, files in data/ are used.
set -e
cd "$(dirname "$0")"
mkdir -p out
javac -cp "lib/*" -d out src/huffman/*.java
java -cp "out:lib/*" huffman.Server "${1:-8000}"
