# X Messenger — Termux MVP

Сервер использует только стандартную библиотеку Python: устанавливать requirements не нужно.

## Запуск сервера
```bash
pkg update -y
pkg install python unzip -y
termux-setup-storage
cd ~/storage/downloads
unzip -o XMessenger_Termux_Project_v3.zip
cd XMessenger/server
python main.py
```

Проверка на телефоне: `http://127.0.0.1:8000/`

Для Android-клиента на этом же телефоне SERVER должен быть `http://127.0.0.1:8000`.
Для эмулятора Android Studio: `http://10.0.2.2:8000`.

Это тестовый MVP. Не выставляй его в открытый интернет: нет HTTPS, push, WebSocket и сквозного шифрования. Перед публичным запуском необходимы аудит безопасности и защищённый хостинг.
