# Nostos

Nostos backs up and restores app data on a rooted Android phone. For each app it saves the private data folder, the APKs, and the permissions the app was running with, then puts them back later. Everything stays on the phone as a plain folder tree under `/sdcard/Nostos`, so you can read it, copy it or delete it with any file manager.

The name is Greek for the return home.

| | |
|---|---|
| Package | `com.eid.nostos` |
| Version | 3.2 (versionCode 23) |
| Android | 11 and newer |
| Root | Required (KernelSU or Magisk) |
| Backup folder | `/sdcard/Nostos` |
| Network | None (the app has no INTERNET permission) |

## Requirements

- **Root.** The app reads and writes `/data/user/0/<package>` and runs shell commands through `su`. Without root it cannot do anything useful. The current build is developed and used on KernelSU; Magisk provides the same `su` interface.
- **Android 11 or newer.** The APK declares `minSdkVersion 29`, so it will also install on Android 10, but 11 and newer is the supported range.
- **Free space** on internal storage, roughly the size of the apps you want to back up.

## Features

**App data**

- Backs up `/data/user/0/<package>` and `/data/user_de/0/<package>` when the app has one, plus the app's own APK files.
- Restore a whole app, or open a backup and restore a single file or folder from inside it.
- Owner, mode and SELinux context are recorded with every backup and applied again on restore.
- A safety snapshot is taken automatically before any restore. The last two are kept, and one button puts the app back the way it was.

**Permissions**

- Runtime permissions, AppOps, battery optimisation exemption, notification permission and enabled accessibility services are saved with each backup and re-applied on restore.

**Backup management**

- A checksum is stored with every backup, and a weekly job verifies them.
- Pin a backup so it is never deleted. Pre-update and pre-restore snapshots are marked and kept.
- Scheduled backups, daily or weekly, with an exceptions list for apps you do not want backed up.
- A Quick Settings tile for a one-tap snapshot, and a foreground service so a backup finishes with the screen off.

**System data**

- SMS/MMS, call log, contacts, Wi-Fi config, Bluetooth config and the three `settings` tables, each in its own section and restorable on its own.
- The screen says what was captured and what is missing on your ROM, instead of failing silently.
- Before writing, the app stops the affected provider or turns Wi-Fi and Bluetooth off, then restores owner, mode and SELinux context, then turns the radios back on.
- A full safety snapshot is taken before any system data restore.
- **Encrypted by default.** System data is packed in the app's private cache, sealed with AES-256-GCM using a key derived from your password (PBKDF2-HMAC-SHA256, 120,000 rounds, fresh salt and IV per backup), and only the sealed `.nst` file reaches `/sdcard/Nostos/_system`. The password is never stored: only a salt and a 16-character verifier. Losing the password means the copies cannot be opened again, by you or by the app.
- App backups stay plain folders on purpose, so you can read and copy them yourself.

**Interface**

- Arabic and English, following the device language.
- No INTERNET permission. Backups never leave the phone on their own.

## Download

Release **v3.2**, page: <https://github.com/eid25/nostos/releases/tag/v3.2>

- [`nostos-3.2.apk`](https://github.com/eid25/nostos/releases/download/v3.2/nostos-3.2.apk), the app (733,570 bytes)
- [`nostos_autobackup-v1.0.zip`](https://github.com/eid25/nostos/releases/download/v3.2/nostos_autobackup-v1.0.zip), the KernelSU module for a daily backup that runs outside the app (4,739 bytes)

```
3ebf399a584b3f1e4d098c25e02c8e78da89bb05700fe8a44996fca8aeca471d  nostos-3.2.apk
0d6eef1eb214b4d7108b83100f569128555c3038b62039b818c21d8979c00484  nostos_autobackup-v1.0.zip
```

Check them after downloading:

```sh
sha256sum nostos-3.2.apk nostos_autobackup-v1.0.zip
```

## Install the app

1. Download `nostos-3.2.apk` from the release page.
2. Allow installing unknown apps for whatever app you download it with (browser or file manager).
3. Install and open it. The app asks for root the first time it needs it, and your root manager shows the prompt.
4. Allow notifications, and exclude the app from battery optimisation, so scheduled backups and the tile work in the background.

## Install the KernelSU module

The module runs one backup pass a day as root, at a time you set, so a battery saver or a task killer cannot stop it. It writes the same `meta.txt` format as the app, so the app lists, verifies and restores those backups like its own.

1. Open KernelSU Manager, then **Modules**, then **Install**.
2. Pick `nostos_autobackup-v1.0.zip`.
3. Reboot. The module starts on boot.
4. Edit `/data/adb/nostos/nostos.conf` to change the time or the app list. The file is created on first install.

The default config:

```sh
# Nostos module settings
HOUR=3
MINUTE=0
KEEP=3
# LIST="com.whatsapp com.telegram.messenger"   # leave empty for all user apps
```

| Key | Meaning |
|---|---|
| `HOUR`, `MINUTE` | When the daily pass runs, 24-hour local time |
| `KEEP` | How many backups to keep per app, newest first |
| `LIST` | Space-separated package names to back up. Empty means every user app |
| `STORE_OVERRIDE` | Optional. Store the backups somewhere other than `/sdcard/Nostos` |

With `LIST` empty, the module backs up every app that has data, skipping `android`, `com.android.*` and `com.google.android.*`.

Run a pass by hand at any time:

```sh
su -c 'sh /data/adb/modules/nostos_autobackup/backup.sh'
```

A backup folder marked `PINNED`, `PREUPDATE` or `PRERESTORE` is never deleted by the rotation.

## Build from source

The app is plain Java with no Gradle and no dependencies. It builds with `aapt2`, `javac`, `d8` and `apksigner` from the Android SDK.

```sh
export ANDROID_SDK=/path/to/android-sdk      # needs build-tools 34 and platform 34
export KS_FILE=/path/to/release.jks          # your signing key
export KS_PASS='the store password'
bash build.sh                                # writes build/nostos.apk
```

`build.sh` refuses to run without `KS_PASS`, and never creates a key on its own. Signing keys and passwords are not in this repository and must never be committed.

`tc/` holds host-side tests that run the generated shell scripts against a fake device tree, plus the encryption round-trip test. They run with plain `javac` and `java`, no device needed.

## Where backups go

```
/sdcard/Nostos/<package>/<YYYYmmdd-HHMMSS>/
    data.tar.gz        the app's private data folder
    user_de.tar.gz     the device-encrypted folder, when the app has one
    apks/              the app's APK files
    meta.txt           owner, mode, SELinux context, size, version code, checksum
```

`meta.txt` is what makes a restore exact: the app reads the recorded owner, mode and SELinux context instead of guessing them.

## Warnings

Read these before you use it on a phone you care about.

- **Restoring system data is dangerous.** Messages, call log, contacts, Wi-Fi and Bluetooth config, and the `settings` tables are not app data. A restore writes over the live database: you can lose messages that arrived after the backup, break telephony, or lose Wi-Fi and Bluetooth pairings. Keep the phone charged, do not do it while you need the phone, and read the screen before you confirm.
- **A restore can break an app.** Data from a different version of the app, or from a different ROM, can crash it. That is why a safety snapshot is taken first: if an app breaks, clear its data and restore the snapshot.
- **Backups are plain files.** There is no encryption. Anything with access to `/sdcard/Nostos` can read the contents, including tokens and messages inside app data. Copy them off the phone when you need to, and delete them when you do not.
- **Test before you trust it.** Back up one app you do not depend on, restore it, and check it works, before you rely on this for anything important.
- **No warranty.** This is a root tool that writes to `/data`. Use it at your own risk. The author is not responsible for lost data, a phone that will not boot, or anything else that follows from using it.

## Repository contents

- `README.md`, this file, with an Arabic section below
- `CHANGELOG.md`
- `module/`, the source of the KernelSU module (`module.prop`, `customize.sh`, `service.sh`, `backup.sh`)

The app's own source is not published in this repository. What is published here is the built APK, the module and its scripts.

---

# نستوس (Nostos)

نستوس تطبيق لأخذ نسخ احتياطية من بيانات التطبيقات واسترجاعها على أندرويد بعد عمل روت. بياخد لكل تطبيق مجلد بياناته الخاصة، وملفات الـAPK، والصلاحيات اللي كان شغال بيها، وبيرجّعهم بعدين. كل حاجة بتتخزن على التليفون نفسه في شجرة مجلدات عادية تحت `/sdcard/Nostos`، تقدر تقراها أو تنسخها أو تمسحها بأي مدير ملفات.

الاسم يوناني ومعناه «الرجوع للبيت».

| | |
|---|---|
| اسم الحزمة | `com.eid.nostos` |
| الإصدار | 2.9 (versionCode 20) |
| أندرويد | 11 وأحدث |
| روت | مطلوب (KernelSU أو Magisk) |
| مجلد النسخ | `/sdcard/Nostos` |
| الشبكة | مفيش (التطبيق مش طالب إذن الإنترنت) |

## المتطلبات

- **روت.** التطبيق بيقرا ويكتب في `/data/user/0/<package>` وبيشغّل أوامر شل عن طريق `su`. من غير روت مفيش حاجة مفيدة بيقدر يعملها. النسخة الحالية متطوّرة ومستخدمة على KernelSU، وMagisk بيوفّر نفس واجهة `su`.
- **أندرويد 11 أو أحدث.** الـAPK مكتوب فيه `minSdkVersion 29`، يعني هيتثبت على أندرويد 10 كمان، لكن المدى المدعوم هو 11 وأحدث.
- **مساحة فاضية** في الذاكرة الداخلية، في حدود حجم التطبيقات اللي عايز تاخد منها نسخة.

## المميزات

**بيانات التطبيقات**

- بياخد نسخة من `/data/user/0/<package>` و`/data/user_de/0/<package>` لو التطبيق عنده واحد، ومعاهم ملفات الـAPK بتاعته.
- استرجاع تطبيق كامل، أو فتح نسخة واسترجاع ملف واحد أو مجلد واحد من جواها.
- المالك والصلاحيات وSELinux context بيتسجلوا مع كل نسخة وبيتطبقوا تاني وقت الاسترجاع.
- نسخة أمان بتتاخد تلقائي قبل أي استرجاع. بيحتفظ بآخر اتنين، وزرار واحد بيرجّع التطبيق زي ما كان.

**الصلاحيات**

- صلاحيات وقت التشغيل، وAppOps، واستثناء تحسين البطارية، وإذن الإشعارات، وخدمات إمكانية الوصول المفعّلة: كلهم بيتسجلوا مع كل نسخة وبيتطبقوا تاني عند الاسترجاع.

**إدارة النسخ**

- بصمة (checksum) متسجلة مع كل نسخة، وفحص أسبوعي بيتأكد منها.
- تثبيت أي نسخة عشان متتمسحش أبداً. ونسخ «قبل تحديث» و«قبل استرجاع» متعلّمة ومحفوظة.
- نسخ مجدول يومي أو أسبوعي، مع قايمة استثناءات للتطبيقات اللي مش عايز تاخد منها نسخة.
- بلاطة في الإعدادات السريعة بتاخد نسخة بضغطة، وخدمة في المقدمة عشان النسخة تكمّل والشاشة مقفولة.

**بيانات النظام**

- الرسائل، وسجل المكالمات، وجهات الاتصال، وإعدادات الواي فاي، وإعدادات البلوتوث، وجداول `settings` التلاتة، كل قسم لوحده وقابل للاسترجاع لوحده.
- الشاشة بتقول إيه اللي اتنسخ وإيه اللي مش موجود على الروم بتاعك، بدل ما تفشل في السكوت.
- قبل الكتابة، التطبيق بيوقف البروفايدر المعني أو بيقفل الواي فاي والبلوتوث، وبعد الكتابة بيرجّع المالك والصلاحيات وSELinux context، وبعدها بيرجّع الاتصال شغال.
- نسخة أمان كاملة بتتاخد قبل أي استرجاع لبيانات النظام.

**الواجهة**

- عربي وإنجليزي، وبيتبع لغة الجهاز.
- مفيش إذن إنترنت. النسخ مش بتطلع من التليفون لوحدها.

## التحميل

الإصدار **v2.9**، صفحة الإصدار: <https://github.com/eid25/nostos/releases/tag/v2.9>

- [`nostos-2.9.apk`](https://github.com/eid25/nostos/releases/download/v2.9/nostos-2.9.apk)، التطبيق (721,282 بايت)
- [`nostos_autobackup-v1.0.zip`](https://github.com/eid25/nostos/releases/download/v2.9/nostos_autobackup-v1.0.zip)، موديول KernelSU لنسخة يومية بتشتغل برّه التطبيق (4,739 بايت)

```
d1be473ec91bc3fb5166768f20bac05b820998fbeddaee9f94b19f645af91c0b  nostos-2.9.apk
0d6eef1eb214b4d7108b83100f569128555c3038b62039b818c21d8979c00484  nostos_autobackup-v1.0.zip
```

اتأكد منهم بعد التحميل:

```sh
sha256sum nostos-2.9.apk nostos_autobackup-v1.0.zip
```

## تثبيت التطبيق

1. نزّل `nostos-2.9.apk` من صفحة الإصدار.
2. اسمح بتثبيت التطبيقات من مصدر غير معروف للتطبيق اللي بتنزّل بيه (متصفح أو مدير ملفات).
3. ثبّته وافتحه. التطبيق بيطلب روت أول مرة يحتاجه، ومدير الروت بتاعك هو اللي بيظهرله الطلب.
4. اسمح بالإشعارات، واستثني التطبيق من تحسين البطارية، عشان النسخ المجدولة والبلاطة يشتغلوا في الخلفية.

## تثبيت موديول KernelSU

الموديول بيشغّل نسخة واحدة كل يوم بصلاحية روت، في الوقت اللي تحدده، عشان موفّر البطارية أو قاتل التطبيقات ميقدرش يوقفه. بيكتب نفس صيغة `meta.txt` بتاعة التطبيق، فالتطبيق بيعرض النسخ دي ويفحصها ويرجّعها زي نسخه.

1. افتح مدير KernelSU، بعدين **Modules**، بعدين **Install**.
2. اختار `nostos_autobackup-v1.0.zip`.
3. اعمل ريستارت. الموديول بيشتغل مع الإقلاع.
4. عدّل `/data/adb/nostos/nostos.conf` لتغيير الوقت أو قايمة التطبيقات. الملف بيتعمل أول تثبيت.

الإعدادات الافتراضية:

```sh
# Nostos module settings
HOUR=3
MINUTE=0
KEEP=3
# LIST="com.whatsapp com.telegram.messenger"   # leave empty for all user apps
```

| المفتاح | المعنى |
|---|---|
| `HOUR` و`MINUTE` | وقت النسخة اليومية، بنظام 24 ساعة وبتوقيت الجهاز |
| `KEEP` | عدد النسخ اللي تتحفظ لكل تطبيق، الأحدث الأول |
| `LIST` | أسماء الحزم اللي تتنسخ، مفصولة بمسافة. فاضية يعني كل تطبيقات المستخدم |
| `STORE_OVERRIDE` | اختياري. تخزين النسخ في مكان غير `/sdcard/Nostos` |

لما `LIST` تكون فاضية، الموديول بياخد نسخة من كل تطبيق عنده بيانات، وبيتخطى `android` و`com.android.*` و`com.google.android.*`.

تشغيل نسخة بإيدك في أي وقت:

```sh
su -c 'sh /data/adb/modules/nostos_autobackup/backup.sh'
```

أي مجلد نسخة فيه `PINNED` أو `PREUPDATE` أو `PRERESTORE` مش بيتمسح في التقليب.

## النسخ بتتخزن فين

```
/sdcard/Nostos/<package>/<YYYYmmdd-HHMMSS>/
    data.tar.gz        مجلد بيانات التطبيق الخاصة
    user_de.tar.gz     المجلد المشفّر على مستوى الجهاز، لو التطبيق عنده واحد
    apks/              ملفات الـAPK بتاعة التطبيق
    meta.txt           المالك، الصلاحيات، SELinux context، الحجم، رقم الإصدار، البصمة
```

`meta.txt` هو اللي بيخلي الاسترجاع مظبوط: التطبيق بيقرا المالك والصلاحيات وSELinux context المسجلين بدل ما يخمّنهم.

## تحذيرات

اقرا الحاجات دي قبل ما تستخدمه على تليفون مهم بالنسبالك.

- **استرجاع بيانات النظام خطر.** الرسائل وسجل المكالمات وجهات الاتصال وإعدادات الواي فاي والبلوتوث وجداول `settings` مش بيانات تطبيقات. الاسترجاع بيكتب فوق قاعدة البيانات الحالية: ممكن تخسر رسائل وصلت بعد النسخة، أو تكسر الاتصال، أو تخسر اقتران الواي فاي والبلوتوث. خلّي التليفون مشحون، ومتعملهاش وانت محتاج التليفون، واقرا الشاشة قبل ما تأكد.
- **الاسترجاع ممكن يكسر تطبيق.** بيانات من إصدار مختلف من التطبيق أو من روم مختلف ممكن تخليه يقع. عشان كده نسخة الأمان بتتاخد الأول: لو تطبيق وقع، امسح بياناته وارجّع نسخة الأمان.
- **النسخ ملفات عادية.** مفيش تشفير. أي حاجة عندها وصول لـ`/sdcard/Nostos` تقدر تقرا المحتوى، بما فيه التوكنات والرسائل اللي جوه بيانات التطبيقات. انقلها برّه التليفون وقت ما تحتاجها، وامسحها وقت ما تخلص.
- **جرّب قبل ما تعتمد عليه.** خد نسخة من تطبيق مش مهم بالنسبالك، وارجّعها، واتأكد إنه شغال، قبل ما تعتمد عليه في حاجة مهمة.
- **مفيش ضمان.** دي أداة روت بتكتب في `/data`. استخدمها على مسؤوليتك. المؤلف مش مسؤول عن بيانات ضايعة، ولا تليفون مش بيفتح، ولا أي حاجة تانية تنتج عن استخدامها.

## محتويات الريبو

- `README.md`، الملف ده، وفيه القسم العربي تحت
- `CHANGELOG.md`
- `module/`، سورس موديول KernelSU (`module.prop`، `customize.sh`، `service.sh`، `backup.sh`)

سورس التطبيق نفسه مش منشور في الريبو ده. اللي منشور هنا هو الـAPK المبني، والموديول وسكربتاته.

هذا المشروع مرخّص تحت GPL-3.0، انظر LICENSE
