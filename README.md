# Radio Auto

Aplicație Android de radio online, făcută pentru a fi folosită și în mașină prin **Android Auto**.

- câte un buton mare pentru fiecare post; Play / Stop jos
- merge în fundal și cu ecranul stins, cu butoane în notificare și pe ecranul blocat
- în Android Auto apare la Media: alegi postul pe ecranul mașinii, iar butoanele de pe volan (următorul / anteriorul) schimbă postul
- dacă pică semnalul pe drum, se reconectează singură
- ține minte ultimul post ascultat

## Lista de posturi

Posturile sunt în `stations.m3u` (același format ca în VLC). Aplicația îl descarcă la fiecare pornire
de pe GitHub, deci un link schimbat aici ajunge pe telefon fără o versiune nouă a aplicației.
O copie a listei e inclusă și în aplicație (`app/src/main/assets/stations.m3u`), pentru prima pornire fără internet.

## Compilare

La fiecare push, GitHub Actions compilează APK-ul (artefactul **RadioAuto-apk**, fișierul `RadioAuto-vX.Y.apk`).

## Android Auto cu aplicații instalate din afara Magazinului Play

O dată, pe telefon: Setări → Android Auto → atinge de 10 ori „Versiune” → acceptă modul dezvoltator →
meniul cu trei puncte → Setări pentru dezvoltatori → bifează „Surse necunoscute”.
