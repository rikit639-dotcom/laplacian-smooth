### Release Notes: v5.0.0

**English**
* Fixed spatial grid intersection detection, closed-loop handling, and duplicate nodes in auto-density mode.
* Fixed thread safety, Undo/Redo cleanup, progress bar tracking, and error reporting.
* Added projection scaling (including `EPSG:4326`), shared-corner locking, and Taubin stability at high strength.

**Russian**
* Исправлены поиск пересечений в сетке, обработка замкнутых контуров и дубликаты узлов в авто-уплотнении.
* Исправлены потокобезопасность, очистка при Undo/Redo, прогресс-бар и вывод ошибок.
* Добавлены учёт масштаба проекции (включая `EPSG:4326`), защита общих углов и устойчивость метода Таубина на высокой силе.