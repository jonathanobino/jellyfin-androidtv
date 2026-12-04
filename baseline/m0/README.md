# Baseline M0 — dati preliminari

Raccolta il 4 dicembre 2026 sulla Fire TV Tank (AFTT), Android 5.1.1 API 22, con Jellyfin Appstore 0.19.10 ARMv7. Questi campioni non costituiscono ancora la baseline completa.

## Build originale

- Tag `v0.19.10`, commit `984181a3d6ab14e9a6d2dcc850c582e1c138bd95`.
- `assembleDebug` riuscito con JDK Temurin 21.0.13.1, Gradle 9.1.0, SDK `/opt/android-sdk` e Build-Tools 36.0.0 selezionato con lo script seguente, passato tramite `--init-script`:

```groovy
gradle.beforeProject { project ->
    project.afterEvaluate {
        def android = project.extensions.findByName('android')
        if (android != null) android.buildToolsVersion = '36.0.0'
    }
}
```

- SHA-256 APK debug: `dce27928b3bf3c4189de783e517554e2d56c1b0ce53bbd3c6e32d79e8927c376`. Il codice era esportato dal tag senza metadati Git e l'APK riporta `0.0.0-dev.1`; non è identico all'APK Appstore installato. L'APK originale prodotto era in `/tmp/jellyfin-original-01910/app/build/outputs/apk/debug/` e potrebbe essere eliminato dal sistema.
- Comando: `JAVA_HOME=/tmp/jellyfin-jdk21 GRADLE_USER_HOME=/tmp/jellyfin-gradle /tmp/jellyfin-original-01910/gradlew -p /tmp/jellyfin-original-01910 --init-script /tmp/jellyfin-buildtools36.init.gradle assembleDebug --no-daemon`.

## Misure

- Tre avvii del processo, con `am force-stop` e `am start -W` verso `StartupActivity`: TotalTime 1703, 1570, 1541 ms. Mediana 1570 ms. Sono tempi della prima activity, non della home popolata; cache OS non svuotata.
- Campione precedente in home dopo il primo avvio: PSS 86831 kB. Campione precedente in background e dispositivo sospeso: 52944 kB. Non sono stati conservati log grezzi per questi valori.
- `home-meminfo.txt`: PSS 80850 kB, home visibile. `home-cpuinfo.txt`: 2,1% per il processo sull'intervallo storico riportato da Android, non una media di uno scenario controllato.
- I file `after-selection-*` registrano PSS 123320 kB e CPU 19% sull'intervallo storico indicato da Android, dopo navigazione e un tentativo di avvio. Il player non è stato confermato: **non considerare questi valori come misure di riproduzione**.
- I successivi file `unverified-*` registrano PSS 181231 kB e CPU 34% sul periodo storico di `dumpsys cpuinfo`. La sessione multimediale riportava stato 0 e velocità 0, l'interfaccia non ha raggiunto lo stato idle e il servizio `media.codec` non era disponibile. Il contesto del campione non è verificato: non usarlo come misura di playback.
- Dopo conferma dell'utente che il video stava scorrendo, `playback-confirmed-meminfo.txt` riporta PSS 185699 kB (181,3 MiB); `playback-confirmed-cpuinfo.txt` riporta 30% per il processo sull'intervallo storico da 10469 a 2049 ms prima della lettura. SurfaceFlinger elenca due SurfaceView. La conferma è osservazionale: la sessione Android riporta stato 0 e il decoder e la modalità server non sono ancora identificati. Un campione non rappresenta picco o media stabile.
- Comandi principali: `adb -s <tank> shell dumpsys meminfo org.jellyfin.androidtv`, `dumpsys cpuinfo` e `dumpsys media.player`. Il file CPU comprende anche altri processi del dispositivo.

## Mancante

Home effettivamente pronta e navigazione con cronometro ripetibile, CPU su intervalli controllati, playback verificato e modalità effettiva del server, avvio video, picchi RAM, test prolungato, versione server e media di prova. Fissare obiettivi numerici solo dopo aver raccolto almeno cinque campioni comparabili per scenario. Le misure precedenti di avvio sono soltanto tre.
