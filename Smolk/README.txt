Смолк — комплект анимаций. Открой smolk.bbmodel в Blockbench → Animate.
Для существующего testpack используй Smolk-testpack.zip: распакуй в plugins/RPEngine/content/ с заменой testpack/entities/smolk.yml и добавлением testpack/skills/smolk.yml, /rp reload, обнови ресурспак, /rp spawn testpack:smolk.
Отдельная папка content/smolk — альтернативный вариант для /rp spawn smolk:smolk. Не ставь оба пака сразу.
Штатные состояния: idle, walk, run, attack, hurt, death, а появление (spawn) играет клип emerge — Смолк вылезает из смолы.
Остальные клипы запускаются через skills в entities/smolk.yml и skills/smolk.yml:

| Клип | Когда играет |
|---|---|
| emerge | при появлении (состояние spawn) |
| roar | взял цель (~onEnterCombat) |
| eat | убил добычу (~onKill) |
| look_around | таймер, рядом никого |
| sniff | таймер, рядом никого |
| dig | таймер, рядом никого |
| lie_down → sleep → wake_up | таймер: лёг, поспал, встал |
| jump | SmolkPounce: прыжок на добычу, толчок даёт leap |

Клип spawn остался свободным. Все задержки — в тиках (20 = секунда), частоту видно по ~onTimer:N.
Если прыжок с leap не нравится, удали в skills/smolk.yml строку leap, останется только поза.
