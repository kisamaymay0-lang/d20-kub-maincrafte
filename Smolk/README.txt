Смолк — комплект анимаций. Открой smolk.bbmodel в Blockbench → Animate.
Для существующего testpack используй Smolk-testpack.zip: распакуй в plugins/RPEngine/content/ с заменой двух файлов, /rp reload, обнови ресурспак, /rp spawn testpack:smolk.
Отдельная папка content/smolk — альтернативный вариант для /rp spawn smolk:smolk. Не ставь оба пака сразу.
Штатные события: spawn, idle, walk, run, attack, hurt, death. В момент 0,30 с челюсть закрывается при укусе.
Дополнительные клипы: sniff, eat, roar, lie_down, sleep, wake_up, dig, look_around, emerge, jump. Для автоматического запуска этих клипов нужна отдельная логика. Прыжок анимирует позу, перемещение выполняет сервер.
