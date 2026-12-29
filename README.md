# Roa Tablet Home v1

La pantalla principal propia de Roa para su **Samsung Galaxy Tab A 10.5
(SM-T597P, Android 10)**: negro y dorado estilo ROA BARBER, con la carita
animada de Remy y asistente por voz, como el Roa Stick AI pero en la tablet
(que sí tiene micrófono y bocina).

## Qué trae

- Reloj y fecha grandes en español, saludo según la hora.
- Clima actual de Brooklyn (Open-Meteo, sin clave).
- Carita animada de Remy dibujada con código (Canvas): parpadea en reposo,
  se ilumina al escuchar, piensa con puntos suspensivos y mueve la boca al
  hablar.
- Botones grandes: **Citas** (Square), **Agenda** (Google Calendar),
  **Música** (YouTube Music), **Tienda** (roleveling.com) y **REMY**.
- Remy por voz: tocas REMY (o su carita), hablas en español, ella responde
  en pantalla y en voz alta. Recuerda la conversación de la sesión.
- Saludo hablado opcional al abrir (se apaga en Ajustes).
- Sin librerías externas: solo Kotlin + framework de Android.

## Cómo compilarla (GitHub Actions, como tus plugins)

1. Crea un repo nuevo en tu GitHub, por ejemplo `Roa-Tablet-Home` (privado
   está bien), y sube todo este proyecto.
2. En el repo, crea el archivo `.github/workflows/build.yml` y pega adentro
   el contenido completo de `build.yml.txt` (está en la raíz de este
   proyecto). Guárdalo con *Commit*.
3. Ve a la pestaña **Actions**: la compilación arranca sola. Cuando termine
   en verde, entra a esa corrida y descarga el artefacto
   **roa-tablet-home-apk**. Adentro viene `app-debug.apk`.

## Cómo instalarla en la tablet

1. Pasa el `app-debug.apk` a la tablet (por cable, Drive, correo, como
   prefieras) y tócalo para instalar.
2. Android va a pedir permiso para instalar desde esa fuente: acéptalo
   (es tu propia app, compilada en tu GitHub).
3. Ábrela una vez y dale permiso del **micrófono** cuando lo pida.
4. Para ponerla como pantalla principal: Ajustes de la tablet >
   Aplicaciones > Aplicaciones predeterminadas > **Aplicación de inicio**
   (o "Pantalla de inicio") > elige **Roa Tablet Home**. Al tocar el botón
   de inicio ya sale tu home. Es reversible: eliges la de Samsung otra vez
   y vuelve todo a como estaba. No se borra nada.

## Tu clave de OpenAI (dentro de la app, nunca por chat)

Remy usa el mismo crédito de API de OpenAI de tu Stick. La clave **no va en
el código**: la pegas tú dentro de la app.

1. En la app, toca **Ajustes** (arriba a la derecha).
2. Pega tu clave, deja el saludo hablado como prefieras y toca **Guardar**.
   Ahí mismo puedes **Probar voz**.
3. Toca **REMY** y háblale.

La clave se guarda solo en la tablet (SharedPreferences). No la mandes por
chat ni la subas al repo.

## Notas técnicas

- Kotlin, una sola Activity, sin AndroidX ni dependencias externas.
- `minSdk 26`, `targetSdk 29` (Android 10, el de la tablet),
  `compileSdk 34`, Gradle 8.7, AGP 8.5.2, JDK 17 en Actions.
- Modelo de voz: reconocimiento en español (`es-US`), respuesta con
  `gpt-4o-mini`, lectura con TextToSpeech en español.
- Los botones Citas/Agenda/Música intentan abrir la app instalada y, si no
  está, abren la página en el navegador.
