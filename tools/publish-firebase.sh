#!/bin/bash
# Publishes the access rules and the functions that wake phones. Run it in Google Cloud Shell, logged in as the
# project's owner: https://shell.cloud.google.com
set -e
cd "$(dirname "$0")/.."
(cd functions && npm ci --no-fund --no-audit)
publish() { npx --yes firebase-tools@15 deploy --only firestore:rules,functions --project scrywolf-c46e7 --force; }
# The first time, Google needs a few minutes to set up its side and turns the functions down until then.
publish || { echo; echo "Google is still setting things up. Trying again in 3 minutes, please leave this open."; sleep 180; publish; }
echo; echo "All done. Notifications are instant now."
