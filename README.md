# Roa Tablet Home v2

La pantalla principal propia de Roa para su **Samsung Galaxy Tab A 10.5
(SM-T597P, Android 10)**: negro y dorado futurista estilo ROA BARBER, con
núcleo/visor de IA y asistente Remy por voz en **modo llamada continuo**,
como el Roa Stick AI pero en la tablet (que sí tiene micrófono y bocina).

## Qué trae la v2

- **Núcleo/visor de IA futurista** dibujado con código (Canvas): formas
  angulares, visor tecnológico con ojos de energía que miran alrededor,
  HUD con segmentos girando, líneas de circuito con pulsos, partículas
  doradas, núcleo hexagonal pulsante y ecualizador de voz. Nada de emoji
  redondo, sin corona.
- **Modo llamada continuo**: tocas a Remy (o el botón REMY) una vez y se
  queda en línea hablando corrido contigo: escucha → responde por voz →
  vuelve a escuchar sola, en bucle, hasta que tocas **COLGAR** o dices
  "adiós" / "cuelga". Indicador en pantalla de EN LLAMADA / ESCUCHANDO /
  HABLANDO. No se escucha a sí misma: solo escucha cuando termina de
  hablar. Si hay silencio o un error de red, reintenta sin salirse.
- **Control total por voz**: sin tocar la pantalla puedes decir
  - "abre citas" / "abre la agenda"
  - "guarda esto: ..." / "anota ..." / "recuerda que ..."
  - "qué tengo guardado" / "qué tengo en la agenda" (te lo lee)
  - "muéstrame mis notas" / "cierra las notas"
  - "borra eso" / "borra la nota 2" / "borra todo" (pide confirmación
    hablada: respondes "sí" o "no")
  - "vuelve al inicio"
  - "adiós" / "cuelga"
  Remy confirma hablando cada acción. Lo que no sea comando de la app va a
  OpenAI como conversación, con tu agenda/notas guardadas como contexto.
- **Guardado persistente**: agenda, notas, recordatorios y clientes se
  guardan en la tablet (JSON en SharedPreferences) y **no se borran al
  cerrar la app**. Botón **Notas** para verlas, agregar escribiendo y
  borrar (con confirmación).
- Botones grandes, solo concepto barbería: **Citas** (Square), **Agenda**
  (Google Calendar), **Notas** y **REMY/COLGAR**. Sin Tienda ni Música.
- Reloj y fecha grandes en español, saludo según la hora, clima actual de
  Brooklyn (Open-Meteo, sin clave).
- Saludo hablado opcional al abrir (se apaga en Ajustes).
- Sin librerías externas: solo Kotlin + framework de Android.

## Cómo compilarla (GitHub Actions, como tus plugins)

1. Sube el proyecto a tu repo de GitHub (el que ya tienes creado sirve).
2. En el repo debe existir `.github/workflows/build.yml` con el contenido
   de `build.yml.txt` (está en la raíz de este proyecto).
3. Ve a la pestaña **Actions**: la compilación arranca sola con cada
   subida. Cuando termine en verde, entra a esa corrida y descarga el
   artefacto **roa-tablet-home-apk**. Adentro viene `app-debug.apk`.

Para actualizar la app más adelante es lo mismo: se sube el código nuevo,
Actions compila, descargas el APK nuevo y lo instalas encima. Tus notas
guardadas y tu clave se quedan, porque viven en la tablet, no en el APK.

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
3. Toca **REMY** y entran en llamada.

La clave se guarda solo en la tablet (SharedPreferences). No la mandes por
chat ni la subas al repo.

## Notas técnicas

- Kotlin, una sola Activity, sin AndroidX ni dependencias externas.
- `minSdk 26`, `targetSdk 29` (Android 10, el de la tablet),
  `compileSdk 34`, Gradle 8.7, AGP 8.5.2, JDK 17 en Actions.
- `versionCode 2`, `versionName "2.0"`.
- Voz: reconocimiento en español (`es-US`), respuesta con `gpt-4o-mini`,
  lectura con TextToSpeech en español. En modo llamada el micrófono se
  cierra mientras Remy habla y al salir de la app se cuelga solo.
- Los botones Citas/Agenda intentan abrir la app instalada y, si no está,
  abren la página en el navegador.
