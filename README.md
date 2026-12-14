# Gatekeeper: Scam & Tracker Shield

**Bedroom Code Studios** · Android 10+ · v1.0

Gatekeeper stands between your phone and the people trying to scam or track you.

| Guard | What it does |
|---|---|
| **Call guard** | Rejects calls from your block list, withheld numbers, scam-prone UK ranges (070, 0871-0873, 09), optionally international numbers, or everyone outside your contacts. Logs every call it screens. |
| **Scam checker** | Share any text, email or link to Gatekeeper (or select text → *Check with Gatekeeper*). It scores it against common UK scam patterns: fake delivery fees, "Hi Mum", bank scares, fake HMRC/DVLA, lookalike web addresses, shortened links and more. Runs entirely on the phone. |
| **Tracker firewall** | An on-phone VPN that answers only DNS lookups. Requests to 150+ known tracking and advertising servers are blocked in every app, and you can see which app tried to contact what. |
| **Dashboard** | Protection status, today's blocked calls and trackers, and the "nosiest" apps. |

## Building the APK

1. Create a repo called `gatekeeper` on GitHub.
2. Upload **everything** in this folder, including the `.github` folder.
3. Open the **Actions** tab. The *Build Gatekeeper APK* workflow runs automatically (or press *Run workflow*).
4. When it goes green, open the run and download **Gatekeeper-APK**, unzip it and install `Gatekeeper.apk` on your phone.

Every build is signed with the same key (`app/gatekeeper.keystore`), so new versions install over old ones and keep your settings.

## First-time setup on the phone

1. **Call guard**: tap *Turn on* and choose Gatekeeper as your *Caller ID & spam app*. Your normal phone app keeps working. On Samsung, this replaces the built-in Hiya spam protection. You can switch back in *Settings → Apps → Choose default apps → Caller ID & spam app*.
2. **Tracker firewall**: tap *Turn on* and accept Android's VPN prompt. A key icon shows while it's on.
   - If *Settings → Connections → More connection settings → Private DNS* is set to a specific provider, set it to **Automatic** or **Off**, otherwise apps bypass the firewall.
   - To keep it on permanently: *Settings → Connections → More connection settings → VPN → Gatekeeper → Always-on VPN*.
   - It can't run at the same time as another VPN app.
3. **Scam checker**: no setup needed. Long-press a suspicious text in Messages → Share → Gatekeeper.

## Project layout

```
app/src/main/java/uk/co/bedroomcodestudios/gatekeeper/
  calls/   CallRules (the blocking rules), GatekeeperScreeningService
  check/   ScamAnalyzer (offline scam scoring)
  vpn/     ShieldVpnService (DNS firewall), DnsPacket, Blocklist
  data/    Store (settings + logs), PhoneNumbers
  ui/      MainActivity + Home, Calls, Check, Trackers screens
app/src/main/assets/trackers.txt   built-in tracker blocklist (one domain per line)
```

## Ideas for next versions

- Scam warnings that pop up automatically when a suspicious text arrives
- Email guard (link with Mailsmith / Gmail)
- Shared scam-number and scam-link reports between users
- Microphone and camera access log
- Data-breach check (Tracesmith)
