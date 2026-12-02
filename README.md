# Naval SE prototyp

En enkel prototyp jag byggde i Java och HTML/Three.js för att testa hur man kan ladda in 3D-modeller i körtid utan att behöva bygga om hela huvudprogrammet.

[Se bilder från demon här (PDF)](demo.pdf)

## Hur det funkar

1. Man packar ihop sin 3D-modell (`model.glb`) och lite metadata (`manifest.json`) i en vanlig `.zip`-fil.
2. Man skickar `.zip`-filen till Java-servern (`POST /models`).
3. Servern kollar att båda filerna finns med, att `.glb`-filen inte är trasig eller har för många trianglar, och att `manifest.json` har namn, version och koordinater för lanternor. Om något saknas får man tillbaka `400 Bad Request` med en lista på vad som är fel.
4. Godkända modeller sparas och kan hämtas via `GET /models`.
5. Webbsidan (`web/index.html`) hämtar modellen och ritar upp båten i Three.js tillsammans med lanternorna på rätt koordinater.

## Starta servern

Gå till mappen `naval-se-prototype` i terminalen och kör:

```bash
mkdir -p out
javac -d out src/se/naval/prototype/*.java
java -cp out se.naval.prototype.Main
```

Öppna sedan `http://localhost:8080` i webbläsaren.

## Testa

I mappen `sample-data` finns två färdiga `.zip`-filer att testa med:

- `corvette-valid.zip` är en enkel båtmodell som blir godkänd och visas i 3D.
- `broken-model.zip` saknar `model.glb` och visar hur valideringen stoppar trasiga filer.


