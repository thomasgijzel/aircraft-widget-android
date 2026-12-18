# Vliegtuig op kaart (Android)

Een Android-widget die het dichtstbijzijnde vliegtuig in de lucht toont, op basis van je locatie:
roepnaam, type, afstand en richting, hoogte (ft), snelheid (kt) en of hij stijgt, daalt of kruist.
In de grote maat staat er een kaart bij met jou en het vliegtuig, zo ver ingezoomd als kan.

- Vliegtuigposities: [adsb.lol](https://adsb.lol) (gratis, geen sleutel nodig)
- Kaart: Esri World Street Map (geen sleutel nodig)
- Tik op een vliegtuig om het te openen op globe.adsbexchange.com

## Installeren

1. Open op je Android-telefoon de pagina **Releases** van deze repository en download `vliegtuig-op-kaart.apk` onder "latest".
2. Open het bestand. Android vraagt of je apps van deze bron wilt toestaan: sta dat toe voor je browser of Bestanden-app.
3. Open de app **Vliegtuig op kaart**:
   - tik op **1. Locatie toestaan**;
   - tik op **2. Locatie altijd toestaan** en kies bij Locatie **Altijd toestaan**. Zonder dit gebruikt de widget je laatst bekende plek.
4. Houd je startscherm ingedrukt → **Widgets** → **Vliegtuig op kaart** → sleep **Dichtstbij vliegtuig** naar je scherm.
   Maak hem groter (4×4 of meer) voor de kaart.

De widget ververst ongeveer elke 15 minuten (Android bepaalt het precieze moment) en direct als je op ↻ tikt.

## Bouwen

Elke push naar `main` bouwt de APK met GitHub Actions en zet hem bij de release **latest**.
Zelf bouwen: `./gradlew assembleDebug` (JDK 17+ en Android SDK nodig).
