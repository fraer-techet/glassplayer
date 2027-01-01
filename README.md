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

## Обновление поверх прошлой сборки
```
unzip -o ~/storage/downloads/glass-player.zip -d ~ && cd ~/glass
git add -A && git commit -m v7 && git push
```
Если APK не ставится из-за подписи, один раз удали старое приложение.

## Что есть
- Главная: «Моя волна» (жанры и «Знакомое / Микс / Новое»), недавнее.
- Лента: треки подписок, похожие на лайки, лайк, репост, отправить.
- Коллекция: лайки, лайки из SoundCloud, репосты, история.
- Плеер: свайп по обложке, двойной тап = лайк, текст, очередь, повтор, таймер сна.
- Настройки: ник SoundCloud, стекло, фон, обложки, скорость.

Лайки, репосты и подписки хранятся на телефоне и в SoundCloud не уходят.
Стримы достаёт NewPipeExtractor (GPLv3): только для себя, в Google Play не выкладывать.

Тексты: LRCLIB, запасной NetEase (неофициальный API), выбор вручную и сдвиг таймингов.

v7: только SoundCloud; рекомендации открываются после 7 дослушанных треков; профили артистов; Slowed и Nightcore.
