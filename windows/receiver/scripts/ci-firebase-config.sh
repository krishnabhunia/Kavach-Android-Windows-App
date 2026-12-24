#!/usr/bin/env bash
# CI only: decides the firebase-config.json that is baked into Kavach Desktop,
# for the Windows build and the macOS build alike (one script, so the two can
# never disagree). Run from windows/receiver; reads KAVACH_DESKTOP_CONFIG and
# writes kind=real|placeholder to $GITHUB_OUTPUT.
set -eo pipefail
# Decide the final firebase-config.json baked into the exe:
#  1. If the committed file already holds a real web key, it WINS — a stale
#     or malformed KAVACH_DESKTOP_CONFIG secret can never clobber it.
#  2. Otherwise, if the secret is set and valid JSON, use the secret.
#  3. Otherwise keep the committed placeholder.
# A missing/malformed secret never crashes the job; a placeholder is just
# classified as such so the release gate blocks it on main.
# NOTE: the node scripts are SINGLE-quoted so bash does not expand ${35}
# or $/ inside the key regex.
committed_real() {
  node -e 'try{const c=require("./firebase-config.json");const k=String(c.apiKey||"");process.exit(/^AIza[0-9A-Za-z_-]{35}$/.test(k)&&!/placeholder|dummy|REPLACE/i.test(k)?0:1)}catch(e){process.exit(1)}'
}
if committed_real; then
  echo "Using the real Firebase web config committed in the repo."
elif [ -n "$KAVACH_DESKTOP_CONFIG" ]; then
  printf '%s' "$KAVACH_DESKTOP_CONFIG" > firebase-config.secret.json
  if node -e 'JSON.parse(require("fs").readFileSync("firebase-config.secret.json","utf8"))' 2>/dev/null; then
    mv firebase-config.secret.json firebase-config.json
  else
    echo "::warning::KAVACH_DESKTOP_CONFIG is not valid JSON; keeping the committed config. Re-save the secret as strict JSON with every key in double quotes, or commit the real web config."
    rm -f firebase-config.secret.json
  fi
fi
KIND=$(node -e 'const c=require("./firebase-config.json");for(const k of ["apiKey","authDomain","projectId","appId"])if(!c[k]){process.stderr.write("missing "+k);process.exit(0)}const key=String(c.apiKey);const real=/^AIza[0-9A-Za-z_-]{35}$/.test(key)&&!/placeholder|dummy|REPLACE/i.test(key);process.stdout.write(real?"real":"placeholder")')
KIND="${KIND:-placeholder}"
echo "kind=$KIND" >> "$GITHUB_OUTPUT"
if [ "$KIND" = "real" ]; then
  echo "Baked in the real Firebase web config (project $(node -p "require('./firebase-config.json').projectId"))."
else
  echo "::warning::Kavach Desktop has only the placeholder Firebase config (secret missing, invalid, or malformed): it cannot connect to Firebase and is not releasable. Set KAVACH_DESKTOP_CONFIG to the real web config as strict JSON, or commit the real web config over firebase-config.json."
fi
