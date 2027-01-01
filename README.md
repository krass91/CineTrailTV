# CineTrail TV 2.5.0

**CineTrail TV** is an open-source Android TV application that turns IMDb movie trailers into a live TV channel, adds a huge movie library, and plays films through **Stremio / Nuvio addons** – a lightweight, TV-first alternative to Stremio.

**CineTrail TV** е приложение за Android TV, което превръща IMDb трейлърите в телевизионен канал, добавя огромна филмова библиотека и възпроизвежда филми чрез **Stremio / Nuvio добавки** – алтернатива на Stremio, създадена специално за телевизор.

| | |
|---|---|
| **Download APK** | [`CineTrail-TV-2.5.0.apk`](CineTrail-TV-2.5.0.apk) (also in [`dist/`](dist/CineTrail-TV-2.5.0.apk)) |
| **Version** | 2.5.0 (versionCode 7) |
| **Package** | `com.cinetrail.tv` |
| **Platform** | Android 7.0+ (API 24), optimised for Android TV / Google TV / TV boxes & D-pad remotes |
| **Size** | ~40.2 MB (42,203,482 bytes) |
| **Signature** | release keystore, APK Signature Scheme v2 + v3 |
| **SHA-256** | `43FD2C9E8A0240746A9C5AF134073ED8D8709AF78AF7E26AD024DD5795BF676E` |

---

## English

### What is CineTrail TV?

CineTrail TV is a **Stremio / Nuvio alternative for Android TV**. It ships **no films, series, streams or addons** – it is only a player and catalog browser. You install the addons you want (Cinemeta, Torrentio, OpenSubtitles, Live TV addons, or your own manifest URLs) or sign in with Stremio via QR code to import your profile's addons.

- **Alternative to Stremio, built for the big screen:** D-pad-first UI, live trailer channel, profile-based settings, QR login, Stremio/Nuvio addon protocol.
- **No bundled content:** the app contains zero pre-installed addons and hosts no copyrighted media. Everything you watch comes from the addons you choose.
- **Works with Stremio and Nuvio addons:** catalogs, metadata, streams, subtitles and Live TV (`catalog`, `meta`, `stream`, `subtitles`, `tv` / `channel` resources), including Cinemeta, Torrentio, OpenSubtitles v3, Public Domain Movies, Famelack Live TV, Pluto TV, USA TV Next, or any manifest URL (`https://…/manifest.json`, `stremio://…`).
- **The biggest trailer library – one single catalog:** a built-in IMDb programme turns official trailers into a 24/7 TV channel ordered **2026 → 1950** with auto-next, and the Library is **one giant IMDb catalog of 2,000,000+ films** with endless infinite scrolling (50 new films loaded automatically on every page), genre sections (All, Action, Adventure, Animation, Biography, Comedy, Crime, Documentary, Drama, Family, Fantasy, History, Horror, Music, Mystery, Romance, Sci-Fi, Sport, Thriller, War, Western) and IMDb title search. There are no duplicated shelves or extra catalogs in the Library.
- **Built-in torrent streaming:** Torrentio `infoHash` streams are downloaded only for the selected file through bundled `libtorrent4j` and served to ExoPlayer via a local Range HTTP server – no external torrent client needed.
- **Subtitles that actually show:** OpenSubtitles v3 with all 73 OpenSubtitles languages, automatic selection in the interface language, custom font size, text colour and manual sync delay (±0.25 s steps, like Stremio).
- **37 interface languages:** Bulgarian and English native strings + 35 machine-translated UI dictionaries.
- **External players:** one button opens the current stream (including local torrent streams) in Kodi, VLC, MX Player or another installed video player, with a foreground service keeping the torrent server alive.
- **Profiles:** separate language, subtitle preferences, subtitle style/delay and enabled addons for every profile.
- **Live TV:** channels from TV addons with HLS/direct playback.

### Screenshots (Android TV 1920×1080)

| | |
|---|---|
| ![Library with Cinemeta catalogs](screenshots/20_v2_4_library.png) | ![Cinemeta catalog browser](screenshots/21_v2_4_catalog.png) |
| ![Home](screenshots/10_v2_home.png) | ![IMDb catalog](screenshots/13_v2_imdb_catalog.png) |
| ![Settings](screenshots/11_v2_settings.png) | ![Interface languages](screenshots/12_v2_languages.png) |
| ![Streams](screenshots/14_v2_streams.png) | ![Torrent playback](screenshots/15_v2_playback.png) |
| ![Player overlay](screenshots/17_v2_player_overlay.png) | ![Trailer channel](screenshots/19_v2_channel.png) |

### Features in detail

**1. Trailer TV channel (does not auto-start)**
- The app opens in the Library; the channel starts only when you select the hero card or "Watch TV Channel" on a film.
- Official IMDb trailers (HLS with MP4 fallback), newest year to oldest (2026 → 1950), up to 14 popular films per year, auto-next and loop, lower-third info, channel bug and clock.
- On playback errors: MP4 fallback → fresh IMDb signed URL → next trailer. Exit dialog returns to the Library.

**2. Library – one single giant catalog (2.5.0)**
- The Library contains **only one catalog**: the full **2,000,000+ IMDb movie catalog**, with **endless infinite scrolling** – 50 new films are loaded automatically whenever you approach the bottom, so new titles keep appearing forever.
- **Genre sections of the same catalog:** a chip row at the top lets you switch between *All*, Action, Adventure, Animation, Biography, Comedy, Crime, Documentary, Drama, Family, Fantasy, History, Horror, Music, Mystery, Romance, Sci-Fi, Sport, Thriller, War and Western – each genre is an endless list from the same giant IMDb catalog.
- **Search inside the catalog:** the Search bar opens a title search across the whole IMDb catalog (empty query resets to all films); results also scroll endlessly.
- No duplicated rows: earlier Cinemeta shelves, built-in year/Top Rated rows and extra catalogs are removed from the Library. Cinemeta and other addons still supply metadata, streams and subtitles for the films you open.

**3. Stremio / Nuvio addons**
- Install by URL or from the ready-made list; enable/disable/remove per profile.
- Stremio QR login: `link.stremio.com` QR code + sign-in code, polling until approved, then imports the addons from the Stremio profile (no password stored).

**4. Streams, torrents, subtitles**
- Stream list with codec awareness: hardware HEVC is detected on Android 7–9 boxes by codec name; on HEVC-capable devices the addon seeder order is preserved like Stremio, only truly unsupported codecs (AV1 / Main10 without decoder) are moved to the end with a ⚠ warning.
- Torrent engine (`libtorrent4j 2.1.0-38`, all 4 ABIs): separate metadata session, only the chosen file, 256 MB sequential read-ahead window, full-bandwidth focus on the awaited piece (fast start, MKV cues, seeks), 6-second stall recovery (`resume` + `forceReannounce`), no `AUTO_MANAGED` pauses, no fatal error screens on transient drops.
- Custom subtitle overlay (SRT/VTT parser + Compose rendering): always visible above controls/buffering, independent of system locale; font size (4 levels), colour (6 colours) and sync delay adjustable in Settings → Subtitles and live in the player's SUBTITLES panel with ◀ ▶ (±0.25 s).

**5. Installation**
1. Copy `CineTrail-TV-2.5.0.apk` to your TV box (USB, network, Downloader, etc.).
2. Allow installation from unknown sources.
3. Open **CineTrail TV**, go to Settings → Addons and install Cinemeta, Torrentio, OpenSubtitles v3, etc. (or sign in with Stremio QR).

Via ADB:
```powershell
adb install -r CineTrail-TV-2.5.0.apk
adb shell am start -n com.cinetrail.tv/.MainActivity
```

### Tech stack & build

- **Language:** Kotlin 2.4.20, Jetpack Compose (BOM 2026.09.00), Material 3
- **Video:** AndroidX Media3 / ExoPlayer 1.8.0 + bundled FFmpeg audio decoder AAR (`app/libs/lib-decoder-ffmpeg-release.aar`)
- **Torrents:** `org.libtorrent4j:libtorrent4j:2.1.0-38` + arm/arm64/x86/x86_64 native libraries
- **Network/images:** OkHttp 4.12.0, Coil 2.7.0
- **Build:** Gradle 9.7.1, AGP 9.1.0, compileSdk 37, targetSdk 36, minSdk 24, JDK 21
- Build the release APK with `build-apk.bat` or `.\gradlew.bat assembleRelease`.

### Legal & disclaimer

CineTrail TV is a personal, non-commercial, open-source project. It is **not affiliated with IMDb, Stremio, Nuvio, Torrentio, OpenSubtitles or any addon provider**. The app does not host, bundle or distribute any films, streams, subtitles or addons; all content is provided by the addons installed by the user. Trailer metadata and videos come from IMDb's public endpoints. You are responsible for complying with the laws of your country and with the terms of the services and addons you use.

---

## Български

### Какво е CineTrail TV?

**CineTrail TV** е Android TV приложение – **алтернатива на Stremio и Nuvio**, направена за телевизор. Приложението **не съдържа филми, сериали, потоци или вградени добавки** – то е само плейър и каталог. Ти инсталираш добавките, които искаш (Cinemeta, Torrentio, OpenSubtitles, Live TV добавки или собствени manifest URL адреси) или влизаш в Stremio с QR код и импортираш добавките от профила си.

- **Алтернатива на Stremio, създадена за големия екран:** интерфейс за дистанционно, ТВ канал с трейлъри, профили, QR вход и Stremio/Nuvio протокол за добавки.
- **Без вградено съдържание:** нула предварително инсталирани добавки и никакви хостнати медии. Всичко, което гледаш, идва от добавките, които сам си избрал.
- **Работи с добавки от Stremio и Nuvio:** каталози, метаданни, потоци, субтитри и Live TV (`catalog`, `meta`, `stream`, `subtitles`, `tv` / `channel`), включително Cinemeta, Torrentio, OpenSubtitles v3, Public Domain Movies, Famelack Live TV, Pluto TV, USA TV Next или произволен URL (`https://…/manifest.json`, `stremio://…`).
- **Най-голямата библиотека от трейлъри:** вграден IMDb канал с официални трейлъри **2026 → 1950** с автоматично следващ и безкраен **IMDb каталог от 2 000 000+ филма**, плюс каталозите на Cinemeta (Popular, Featured, New, жанрове, години) с безкрайно скролване.
- **Вграден торент плейър:** Torrentio `infoHash` потоци се теглят само за избрания файл чрез `libtorrent4j` и се сервират на ExoPlayer през локален Range HTTP сървър – без външен торент клиент.
- **Субтитри, които наистина се виждат:** OpenSubtitles v3 с всички 73 езика на OpenSubtitles, автоматичен избор на езика на интерфейса, размер на шрифта, цвят и ръчна синхронизация (±0.25 сек, като в Stremio).
- **37 езика на интерфейса:** български и английски оригинални текстове + 35 машинно преведени речника.
- **Външни плеъри:** с един бутон отваряш потока (вкл. локалния торент поток) в Kodi, VLC, MX Player или друг инсталиран плеър, като foreground service пази торент сървъра жив.
- **Профили:** отделен език, настройки на субтитрите и включени добавки за всеки профил.
- **Live TV:** канали от TV добавки с HLS/директно възпроизвеждане.

### Екранни снимки (Android TV 1920×1080)

| | |
|---|---|
| ![Библиотека с Cinemeta каталози](screenshots/20_v2_4_library.png) | ![Каталог на Cinemeta](screenshots/21_v2_4_catalog.png) |
| ![Начало](screenshots/10_v2_home.png) | ![IMDb каталог](screenshots/13_v2_imdb_catalog.png) |
| ![Настройки](screenshots/11_v2_settings.png) | ![Езици на интерфейса](screenshots/12_v2_languages.png) |
| ![Потоци](screenshots/14_v2_streams.png) | ![Възпроизвеждане на торент](screenshots/15_v2_playback.png) |
| ![Панел на плейъра](screenshots/17_v2_player_overlay.png) | ![ТВ канал с трейлъри](screenshots/19_v2_channel.png) |

### Функции в детайли

**1. ТВ канал с трейлъри (не тръгва сам)**
- Приложението стартира в Библиотеката; каналът тръгва само когато избереш херо картата или „ГЛЕДАЙ ТВ ЕФИРА“ от филм.
- Официални IMDb трейлъри (HLS с MP4 fallback), от най-новата към най-старата година (2026 → 1950), до 14 популярни филма на година, автоматично следващ и цикъл, долна трета, канален bug и часовник.
- При грешка: MP4 fallback → нов подписан линк от IMDb → следващ трейлър. Изходът връща в Библиотеката.

**2. Библиотека – само един огромен каталог (2.5.0)**
- В Библиотеката има **само един каталог** – целият **IMDb каталог от 2 000 000+ филма** с **безкрайно скролване** – при приближаване към дъното автоматично се зареждат по 50 нови филма, така че постоянно излизат нови заглавия.
- **Жанрови раздели от същия каталог:** лента с бутони в горната част превключва между *ВСИЧКИ*, Екшън, Приключение, Анимация, Биография, Комедия, Криминален, Документален, Драма, Семеен, Фентъзи, Исторически, Ужас, Музика, Мистерия, Романтика, Фантастика, Спорт, Трилър, Военен и Уестърн – всеки жанр е безкраен списък от същия голям IMDb каталог.
- **Търсене в каталога:** бутонът „ТЪРСИ“ отваря търсене по заглавие из целия IMDb каталог (празно поле връща всички филми); резултатите също се скролват безкрайно.
- Без дублиращи се редове: предишните Cinemeta рафтове, вградените години/ТОП ОЦЕНЕНИ и други каталози са премахнати от Библиотеката. Cinemeta и останалите добавки продължават да доставят метаданни, потоци и субтитри за отворените филми.

**3. Stremio / Nuvio добавки**
- Инсталиране по URL или от готов списък; включване/изключване/премахване за всеки профил.
- Stremio QR вход: QR код и код за `link.stremio.com`, polling до потвърждение, после автоматичен импорт на добавките от Stremio профила (без запазване на парола).

**4. Потоци, торенти, субтитри**
- Списък с потоци със съобразяване на кодеците: хардуерен HEVC се разпознава на Android 7–9 TV box-ове по име на кодека; на устройство с HEVC декодер се запазва подредбата по сийдъри като в Stremio, а само наистина неподдържаните (AV1 / Main10 без декодер) отиват в края с ⚠.
- Торент двигател (`libtorrent4j 2.1.0-38`, всички 4 ABI): отделна metadata сесия, само избраният файл, 256 MB последователен прозорец напред, пълна честотна лента върху чаканото парче (бърз старт, MKV cues, seek), възстановяване при 6 сек застой (`resume` + `forceReannounce`), без `AUTO_MANAGED` паузи и без екрани за грешка при временни прекъсвания.
- Собствен субтитри слой (SRT/VTT парсер + Compose): винаги видим над контролите и буферирането, независимо от системния език; размер на шрифта (4 нива), цвят (6 цвята) и закъснение за синхронизация – в Настройки → Субтитри и на живо в панела СУБТИТРИ с ◀ ▶ (±0.25 сек).

**5. Инсталация**
1. Копирай `CineTrail-TV-2.5.0.apk` на телевизора/бокса (USB, мрежа, Downloader и др.).
2. Разреши инсталиране от неизвестни източници.
3. Отвори **CineTrail TV** → Настройки → Добавки и инсталирай Cinemeta, Torrentio, OpenSubtitles v3 и др. (или влез със Stremio QR код).

През ADB:
```powershell
adb install -r CineTrail-TV-2.5.0.apk
adb shell am start -n com.cinetrail.tv/.MainActivity
```

### Технологии и компилиране

- **Език:** Kotlin 2.4.20, Jetpack Compose (BOM 2026.09.00), Material 3
- **Видео:** AndroidX Media3 / ExoPlayer 1.8.0 + вграден FFmpeg аудио декодер (`app/libs/lib-decoder-ffmpeg-release.aar`)
- **Торенти:** `org.libtorrent4j:libtorrent4j:2.1.0-38` + arm/arm64/x86/x86_64
- **Мрежа/изображения:** OkHttp 4.12.0, Coil 2.7.0
- **Build:** Gradle 9.7.1, AGP 9.1.0, compileSdk 37, targetSdk 36, minSdk 24, JDK 21
- Release APK: `build-apk.bat` или `.\gradlew.bat assembleRelease`.

### Правно уточнение

CineTrail TV е личен, некомерсиален open-source проект и **не е свързан с IMDb, Stremio, Nuvio, Torrentio, OpenSubtitles или доставчици на добавки**. Приложението не хоства, не съдържа и не разпространява филми, потоци, субтитри или добавки; цялото съдържание идва от добавките, инсталирани от потребителя. Метаданните и трейлърите идват от публичните endpoint-и на IMDb. Отговорността за спазване на законите в твоята държава и условията на използваните услуги и добавки е твоя.
