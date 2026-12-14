# Gatekeeper: Scam & Tracker Shield

**Bedroom Code Studios** · Android 10+ · v1.2

Gatekeeper stands between your phone and the people trying to scam or track you.

| Guard | What it does |
|---|---|
| **Call guard** | Rejects calls from your block list, withheld numbers, scam-prone UK ranges (070, 0871-0873, 09), optionally international numbers, or everyone outside your contacts. Logs every call it screens. |
| **Scam checker** | Share any text, email or link to Gatekeeper (or select text → *Check with Gatekeeper*). It scores it against common UK scam patterns: fake delivery fees, "Hi Mum", bank scares, fake HMRC/DVLA, lookalike web addresses, shortened links and more. Runs entirely on the phone. |
| **Tracker firewall** | An on-phone VPN that answers only DNS lookups. Requests to 150+ known tracking and advertising servers are blocked in every app, and you can see which app tried to contact what. |
| **Message watch** *(v1.1)* | Checks new texts and emails as they arrive (Messages, WhatsApp, Gmail, Outlook and more) and pops up a warning if one looks like a scam. |
| **Shared scam reports** *(v1.1)* | Report scam numbers and websites with one tap. Everyone's reports are blocked by the call guard and firewall and flagged by the checker. Server: `server/` folder. |
| **Mic & camera log** *(v1.1)* | Records every time the microphone or camera switches on, which app was on screen and whether the screen was off. |
| **Password leak check** *(v1.1)* | Checks a password against 900M+ leaked passwords without it ever leaving the phone (k-anonymity). |
| **Tracker guide** *(v1.2)* | Tap any entry in Live activity to see which company runs the server, what it does, why it was blocked and which apps contacted it. |
| **Dashboard** | Animated protection status, today's blocked calls, trackers and scam warnings, and the "nosiest" apps. |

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

## Shared reports server

Upload `server/gatekeeper/` to the top level of bedroomcodestudios.co.uk with FileZilla, so these work:

- `https://bedroomcodestudios.co.uk/gatekeeper/api/`: health check
- `.../api/report.php`: receives reports
- `.../api/feed.php`: the list every phone downloads (every 6 hours)

Reports are stored in `gatekeeper/data/reports.json`, which is blocked from the web. Change `GK_MIN_REPORTERS` in `api/store.php` to 2 or 3 once other people use the app, so one person can't get a number blocked for everyone.
