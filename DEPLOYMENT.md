# Installing the LewapCloud Android client on a physical phone

Step-by-step guide for putting the app on a phone (e.g. `192.168.1.120`) that
talks to a LewapCloud server running on another phone over the LAN. The full
two-sided procedure lives in the server repo's
[`DEPLOYMENT.md`](../LewapCloud/DEPLOYMENT.md); this file covers the client.

Helper script (IPs are parameters — nothing is hardcoded):

| Script | Runs on | Purpose |
| ------ | ------- | ------- |
| `scripts/deploy-client.sh` | the dev machine | build + install the app (adb or HTTP sideload) |

---

## 1. Prerequisites

- The server is up and reachable at `https://<server-phone-ip>:8082`
  (see the server repo's `DEPLOYMENT.md`).
- The CA bundled in the app (`app/src/main/res/raw/lewapca.crt`) matches the
  CA that issued the server's certificate. This is true out of the box: both
  come from the dev machine's `~/.lewapcloud/certs/`. If the server repo's CA
  was ever recreated (`gen-certs.sh --force`), copy its new `ca.crt` over
  `app/src/main/res/raw/lewapca.crt` and rebuild.

## 2. Build + install

From the client repo, pick one method:

### 2a. Via adb (recommended)

Enable **Developer options → USB debugging** on the phone (or wireless
debugging), connect by USB (or `adb connect <phone-ip>` for Wi-Fi), then:

```bash
scripts/deploy-client.sh                          # USB, single device
scripts/deploy-client.sh --connect 192.168.1.120 # wireless debugging
scripts/deploy-client.sh --serial <serial>        # multiple devices
```

**Wireless debugging caveat (Android 11+):** the phone refuses `adb connect`
until it has been *paired* once with a 6-digit code, and the **pairing port
differs from the connect port**. Pair first (Developer options → Wireless
debugging → *Pair device with pairing code*):

```bash
scripts/deploy-client.sh --pair 192.168.1.120:<pairing-port>   # one-time
scripts/deploy-client.sh --connect 192.168.1.120:<connect-port>
```

Both ports are shown under Developer options → Wireless debugging (the
connect port is the one next to the IP; the pairing port appears in the
pairing dialog). Pairing survives reboots; only the connect port may change.

### 2b. Via HTTP sideload (no adb)

```bash
scripts/deploy-client.sh --method serve
```

The script prints two URLs — open them **on the phone** (same Wi-Fi):

1. `http://<dev-machine-ip>:8000/lewapcloud-client-debug.apk` — download,
   tap the file, allow "install unknown apps" for the browser when prompted.
2. `http://<dev-machine-ip>:8000/ca.crt` — *optional*, see step 3.

The build produces the **debug** APK (the release build is unsigned and
cannot be installed as-is). That is fine for private LAN use; add a signing
config before shipping a release.

## 3. Certificates — what actually needs installing

- **The app: nothing.** It bundles the private CA
  (`res/raw/lewapca.crt`) and trusts it via `network_security_config.xml`
  (a `<base-config>`, so any server URL/IP works without rebuilding).
- **The phone's browser (web GUI only): install the CA** if you want
  `https://<server-phone-ip>:8082` without a warning:
  get `ca.crt` onto the phone (the `--method serve` URL above, or `scp` it
  from the dev machine) → Settings → Security → Install a certificate →
  **CA certificate** (path/name varies by manufacturer; on Pixel:
  Settings → Security → Encryption & credentials → Install a certificate →
  CA certificate).

## 4. First run

1. Open the app.
2. **Settings → Server URL** → `https://<server-phone-ip>:8082`
   (e.g. `https://192.168.1.252:8082`) → save.
3. Log in (first-run server account is `admin` / `admin123` — change the
   password afterwards in the server's web GUI).

## 5. Future updates

```bash
scripts/deploy-client.sh            # rebuild + reinstall (adb)
```

Re-running the script replaces the app; login/session data is kept (same
application id). If the server's IP changed, update it in the app's Settings.

## Troubleshooting

| Symptom | Cause / fix |
| ------- | ----------- |
| App login fails with a TLS/certificate error | The server cert isn't issued by the bundled CA (CA recreated?) or its SAN doesn't cover the IP you entered. Re-run the server's `deploy-server.sh --ip <ip>` and make sure the app's Settings URL uses that same IP. |
| `adb: no permissions` / device not listed | USB debugging not enabled, or cable/authorization issue — accept the RSA fingerprint prompt on the phone. |
| Sideloaded APK is blocked | Allow "install unknown apps" for the browser/file manager in the prompt or app settings. |
| Browser warns about the certificate | Expected until `ca.crt` is installed (step 3). The app is unaffected. |