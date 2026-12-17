# Miner Bot (Fabric 1.20.1)

Kerak: Fabric Loader 0.15+, Fabric API 0.92.x (1.20.1), Java 17.

## Jarni GitHub'da qurish (kompyuterga hech narsa o'rnatmasdan)
1. github.com da bo'sh repo oching (New repository).
2. Shu papkadagi hamma fayllarni (`.github` papkasi ham!) repoga yuklang
   (Add file -> Upload files).
3. Repoda "Actions" bo'limiga kiring -> "build" ishga tushadi (~3-5 daqiqa).
4. Tugagach, o'sha ishga kirib pastdagi "Artifacts" dan `minerbot-jar` ni yuklab oling,
   zip ichidagi `minerbot-1.0.0.jar` ni `.minecraft/mods` ga tashlang
   (yonida Fabric API jar ham bo'lsin).

## Kompyuterda qurish
Gradle 8.6 va JDK 17 o'rnatilgan bo'lsa: `gradle build` -> `build/libs/minerbot-1.0.0.jar`

## Buyruqlar
/miner craft                       (crafting tablega qarab turib) yoki /miner craft x y z
/miner mine x1 y1 z1 x2 y2 z2      qazish hududi
/miner ores olmos zumrad           diamond emerald iron gold copper coal lapis redstone quartz all
/miner trip 27                     nechta ruda yig'ilganda crafting tablega borsin
/miner fortune 3
/miner start | stop | status
Botni o'ng tugma bilan bossangiz, ichidagi narsalarni beradi.
Crafting table yoniga sandiq qo'ysangiz, bloklarni o'sha yerga soladi.
