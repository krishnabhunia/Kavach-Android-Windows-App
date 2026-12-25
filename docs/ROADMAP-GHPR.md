# Kavach change requests

| Queue | Request | Status | Issue | Design | PR and version |
|---|---|---|---|---|---|
| Q3 | Windows Desktop Calls quick filters, resize and copy <!-- ghpr-request: 8fb8401b-9750-4cba-a208-7ebb66e74da7 --> | Approved · built in PR #79 on 21 Dec 2026 IST | [#78](https://github.com/krishnabhunia/Kavach-Android-Windows-App/issues/78) | [KC-A-r1](designs/KC-A-r1.html) | [#79](https://github.com/krishnabhunia/Kavach-Android-Windows-App/pull/79) · 1.22.0 |
| Q4 | Windows Desktop Location map: tracking path line vs Locate now single arc | Released in 1.23.0 on 24 Dec 2026 IST · approved with defaults Q1–Q6, built in PR #80 on 21 Dec 2026 IST | [#81](https://github.com/krishnabhunia/Kavach-Android-Windows-App/issues/81) | [KL-r1](designs/KL-r1.html) | [#80](https://github.com/krishnabhunia/Kavach-Android-Windows-App/pull/80) · [1.23.0](https://github.com/krishnabhunia/Kavach-Android-Windows-App/releases/tag/claude-v1.23.0) |

The owner approved option A in the Calls design review for Kavach Desktop on Windows only.
The review file includes all three options for comparison and opens on A.
Its SHA-256 is `d3648b1b37ad4e92e9a906dfd23f033d190d55e751a94baf25700369e0f25f4b`.

Q4: the owner approved KL-r1 with the recommended defaults for Q1–Q6 for Kavach Desktop on Windows only.
Live tracking joins every point of the session, Start to Stop, with a straight solid blue line.
Locate now draws one red dashed arc from the last ping to the current fix and deletes the earlier arc.
Older pins are grey dots and are never joined.
Its SHA-256 is `810b1dde2e2cb0fc7c2a227e66c022e112f8783e1afc90e5f2a67512665ee97f`.
PR #80 was merged on 24 Dec 2026 IST and release `claude-v1.23.0` carries it.
The 8-step device checklist in `windows/receiver/README.md` ("Location map lines (1.23.0)") has not been run on a real PC and phone yet.
