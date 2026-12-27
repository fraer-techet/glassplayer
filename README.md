# Glass — ч/б плеер с Liquid Glass

## Сборка APK прямо с телефона (GitHub Actions)
1. Создай пустой репозиторий на github.com.
2. В Termux:
```
pkg install git gh unzip
gh auth login
termux-setup-storage
unzip ~/storage/downloads/glass-player.zip -d ~ && cd ~/glass
git init -b main && git add . && git commit -m init
git remote add origin https://github.com/ТВОЙ_НИК/РЕПО.git
git push -u origin main
```
3. На GitHub: Actions → APK → скачай артефакт glass-apk, распакуй, установи.

## SoundCloud
Вкладка Cloud: впиши ник (из адреса soundcloud.com/ник), выбери «Лайки», «Треки» или «Поиск» и нажми «Ввод».
Ссылки на плейлисты и треки тоже работают. Входа в аккаунт нет: видно только публичное.

Стримы достаёт NewPipeExtractor (GPLv3), без API-ключей.
- Это против правил SoundCloud, поэтому только для себя, в Google Play не выкладывать.
- Если SoundCloud что-то поменяет и треки перестанут играть, обнови версию NewPipeExtractor в app/build.gradle.kts.
- Go+ треки не играют.

## Остальное
- Android 12+, преломление стекла и жидкий фон с Android 13+.
- Тексты берутся из LRCLIB (с таймингами). Genius открывается в браузере.
