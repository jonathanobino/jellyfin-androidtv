# AGENTS.md — note per gli agenti su questo fork

Fork personale (`org.jellyfin.androidtv.lite`, branch `lite/m1-continue`) per la
Fire Stick "Tank" (Android 5.1, API 22). La policy di build della macchina
(quanti build per volta, lock, wrapper `gbuild`) è quella in
`/home/jonathan/Documents/Projects/AGENTS.md`: vale anche qui, nessuna eccezione.

## Build

- Serve **JDK 21** (Temurin 21.0.13.1; la macchina ha anche un JDK 17 di default
  che per questo progetto *non* basta: Gradle fallisce con
  `Cannot find a Java installation … matching: {languageVersion=21}`).
  In questa sessione è stato usato un JDK temporaneo in
  `/tmp/jdk21-dl/jdk-21.0.13.1+2`; se manca, scaricarlo di nuovo lì o
  registrarlo in `~/.gradle/gradle.properties` senza toccare file del repo.
- SDK: `ANDROID_HOME=/home/jonathan/Android/Sdk` (o `sdk.dir` in un
  `local.properties` locale, mai committato).
- Esempio (una build alla volta, mai in parallelo):

  ```sh
  export JAVA_HOME=/tmp/jdk21-dl/jdk-21.0.13.1+2
  export ANDROID_HOME=$HOME/Android/Sdk
  gbuild :app:testDebugUnitTest :app:assembleDebug
  ```

  Nota: filtrare i test Kotest con un solo `--tests "*QualcosaTests"` può far
  fallire l'engine (`initializationError` sugli spec ignorati); in caso di
  dubbio, eseguire la suite unitaria intera senza filtri.

## ⚠️ Firma degli APK debug (importante, già successo)

`assembleDebug` firma con la chiave debug standard di Gradle
(`~/.android/debug.keystore`, certificato SHA-256 `e2ee00a6…`), ma sulla Tank
l'installata (`org.jellyfin.androidtv.lite.debug`) è firmata con
**`~/Downloads/debug.keystore`** (SHA-256 `39c5ae68…`, la stessa di Plume e
RedBullTV). Conseguenza: `adb install -r` dell'APK debug appena buildato
**fallisce** (`INSTALL_FAILED_UPDATE_INCOMPATIBLE`). Non disinstallare per
forza: si perde il login memorizzato in app (i dati sul server Jellyfin
restano). Invece **ri-firmare una copia** dell'APK con la chiave giusta —
il codice non cambia, cambia solo la firma:

```sh
BT=$HOME/Android/Sdk/build-tools/36.0.0   # o l'ultima build-tools presente
SRC=app/build/outputs/apk/debug/jellyfin-androidtv-v0.19.10-lite.1-debug.apk
# alias/password NON in questo file: leggili da keystore.properties di Plume
export KS_PASS=$(grep '^storePassword=' ../firetv-custom-launcher/keystore.properties | cut -d= -f2-)
export KEY_PASS=$(grep '^keyPassword=' ../firetv-custom-launcher/keystore.properties | cut -d= -f2-)
export KS_ALIAS=$(grep '^keyAlias=' ../firetv-custom-launcher/keystore.properties | cut -d= -f2-)
$BT/zipalign -f -p 4 "$SRC" /tmp/aligned.apk
$BT/apksigner sign --ks $HOME/Downloads/debug.keystore \
  --ks-key-alias "$KS_ALIAS" --ks-pass env:KS_PASS --key-pass env:KEY_PASS \
  --v1-signing-enabled true --v2-signing-enabled true --v3-signing-enabled false \
  --min-sdk-version 22 --out /tmp/jellyfin-lite-debug-signed.apk /tmp/aligned.apk
$BT/apksigner verify --print-certs /tmp/jellyfin-lite-debug-signed.apk
# atteso: SHA-256 digest 39c5ae689e5c4368e4ba43efbd516ff2e704238c55c1d34a35433549266dea29
adb -s <tank>:5555 install -r /tmp/jellyfin-lite-debug-signed.apk   # aggiorna sul posto
```

Alternativa più pulita (non ancora adottata): uno `--init-script` Gradle che
imposti `signingConfig` del build type `debug` a `~/Downloads/debug.keystore`,
così gli APK escono già firmati bene.

## Altre trappole note

- La variante **debug** ha applicationId `org.jellyfin.androidtv.lite.debug`,
  la release `org.jellyfin.androidtv.lite`. Entrambe dichiarano il provider
  Plume con authority letterale `dev.plume.jellyfin`: **non possono stare
  installate insieme** (installazione della seconda rifiutata per authority
  duplicata). Sulla Tank si usa la debug.
- L'app Jellyfin **ufficiale** (`org.jellyfin.androidtv`) è installata accanto
  e non va toccata: non espone il provider Plume (è nel fork lite).
- Integrazione Plume: provider in `integration/plume/`
  (`v1/continue_watching` + `v1/watchlist` dai favoriti). Il vecchio
  `LeanbackChannelWorker`/`TvContract`/WorkManager è stato rimosso dal fork
  lite: sulla Tank (API 22) quel percorso non veniva usato.
