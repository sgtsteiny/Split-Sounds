#!/usr/bin/env bash
set -euo pipefail

# Phone-friendly helper for generating a private Android release keystore in GitHub Codespaces.
# All sensitive files are created strictly inside /tmp (outside the Git repository) and deleted
# as soon as you finish copying them into your password manager and GitHub Repository Secrets.

TMP_DIR="/tmp/split-sounds-key"
KEYSTORE_FILE="$TMP_DIR/split-sounds-release.jks"
BASE64_FILE="$TMP_DIR/KEYSTORE_BASE64.txt"
PASSWORD_FILE="$TMP_DIR/STORE_AND_KEY_PASSWORD.txt"

cleanup() {
  rm -rf "$TMP_DIR"
}
trap cleanup EXIT

if ! command -v keytool >/dev/null 2>&1; then
  echo "keytool was not found. Installing openjdk-21-jre-headless..."
  sudo apt-get update -qq && sudo apt-get install -y -qq openjdk-21-jre-headless
fi

rm -rf "$TMP_DIR"
mkdir -p "$TMP_DIR"
chmod 700 "$TMP_DIR"

echo ""
echo "=== Split Sounds Release Key Generator ==="
echo "Press ENTER to auto-generate a strong random password (easiest on a phone),"
echo "or type your own password (at least 6 characters):"
read -r -s -p "Password: " USER_PASS
echo ""

if [ -z "$USER_PASS" ]; then
  USER_PASS="$(LC_ALL=C tr -dc 'A-Za-z0-9' </dev/urandom | head -c 24 || true)"
  echo "Generated a 24-character strong password."
elif [ "${#USER_PASS}" -lt 6 ]; then
  echo "Password must be at least 6 characters. Please run the script again."
  exit 1
fi

keytool -genkeypair \
  -v \
  -keystore "$KEYSTORE_FILE" \
  -storetype PKCS12 \
  -keyalg RSA \
  -keysize 2048 \
  -validity 10000 \
  -alias upload \
  -storepass "$USER_PASS" \
  -keypass "$USER_PASS" \
  -dname "CN=Split Sounds, O=sgtsteiny, C=US" >/dev/null 2>&1

base64 "$KEYSTORE_FILE" | tr -d '\n' > "$BASE64_FILE"
printf '%s' "$USER_PASS" > "$PASSWORD_FILE"
chmod 600 "$KEYSTORE_FILE" "$BASE64_FILE" "$PASSWORD_FILE"

echo ""
echo "Done! Your private key files are temporarily stored in /tmp (OUTSIDE Git)."
echo ""
echo "Add these 3 GitHub Secrets (Settings -> Secrets and variables -> Actions):"
echo "  1. KEYSTORE_BASE64  -> Select All & Copy from KEYSTORE_BASE64.txt"
echo "  2. STORE_PASSWORD   -> Select All & Copy from STORE_AND_KEY_PASSWORD.txt"
echo "  3. KEY_PASSWORD     -> Same value from STORE_AND_KEY_PASSWORD.txt"
echo ""
echo "IMPORTANT: Also save BOTH values in your password manager as a backup!"
echo ""

if command -v code >/dev/null 2>&1; then
  echo "Opening both files in Codespaces editor tabs for easy Select All -> Copy..."
  code "$PASSWORD_FILE" "$BASE64_FILE" || true
else
  echo "File paths (outside Git):"
  echo "  $PASSWORD_FILE"
  echo "  $BASE64_FILE"
fi

echo ""
read -r -p "Press ENTER once you have saved the 3 GitHub Secrets to securely delete the temp files..."
echo "Temporary key files deleted from /tmp."
