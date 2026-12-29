# Roa Tablet Home v4

La pantalla principal propia de Roa para su **Samsung Galaxy Tab A 10.5
(SM-T597P, Android 10)**: negro y dorado futurista estilo ROA BARBER, con
núcleo/visor de IA y asistente Remy por voz en **modo llamada continuo**,
como el Roa Stick AI pero en la tablet (que sí tiene micrófono y bocina).

## Qué trae la v4 (nuevo)

- **Sin botón REMY/COLGAR**: hablar y colgar es **tocando a Remy** (el
  visor) una vez para entrar en llamada y otra vez para colgar. El
  indicador **EN LLAMADA · ESCUCHANDO/HABLANDO** sigue visible.
  Botones grandes: **Citas, Agenda, Notas, Clientes** (+ ⚙ Ajustes arriba).
- **TODO dentro de la app**: citas, agenda, notas, clientes y
  recordatorios se crean, se guardan y se ven **ahí mismo en la tablet**.
  Nada de abrir navegador ni apps externas para eso. **Square tampoco**:
  solo se abre si Roa dice explícitamente **"abre Square"** (igual Google
  Calendar solo con "abre Google Calendar").
- **Agenda/citas propias que funcionan por voz**: comandos locales antes
  de OpenAI, en español e inglés:
  - "agéndame Juan mañana a las 3" / "créame una cita, fulano, a las 4" /
    "ponme una cita..." / "apúntame..." / "agenda esto..." /
    "schedule Juan tomorrow at 3" → crea la cita ahí mismo y confirma.
    Si no das el nombre, Remy pregunta y tu próxima frase completa el pedido.
  - **Aviso hablado**: Remy avisa **15 minutos antes** y **a la hora** de
    la cita (usa el sistema de recordatorios/alarma de la app). Al borrar
    la cita se cancelan sus avisos.
  - "qué citas tengo" / "qué tengo hoy" / "mi agenda" → te las lee.
  - "muéstrame mis citas" / "abre la agenda" → lista dentro de la app.
  - "borra/cancela la cita de Juan" → pide confirmación hablada.
  - Lo que quieras agendar, algo importante o lo que sea, queda en tu
    agenda dentro de la app (nombre, fecha/hora si la dices, nota).
  - Botón **Citas** = todas tus citas; botón **Agenda** = las de hoy.
    En ambos puedes agregar (nombre + cuándo, ej. "mañana a las 3") y
    borrar con confirmación, sin salir de la app.
- **"Créame una nota..."** → crea la nota por voz y confirma. También
  "anota...", "guarda esto...", "create a note...". Si no dices el texto,
  Remy pregunta y tu próxima frase es la nota.
- **"Créame este cliente, fulano, esto y esto"** → crea el cliente con
  **todos los detalles que digas** (corte y notas) y confirma. También
  "guarda el cliente Juan, corte fade", "agéndame un cliente Juan mañana
  a las 3, corte fade" (lo guarda **y** lo agenda con aviso). "Qué corte
  tiene Juan" y "muéstrame mis clientes" siguen funcionando.
- Remy ya sabe que **sí tiene acceso** a tu agenda, citas, notas, clientes
  y recordatorios guardados en la tablet: no dice que no tiene acceso ni
  te manda a Square. Si una frase de agendar/guardar no calza con un
  comando local, OpenAI confirma y la app lo guarda de verdad con un
  marcador interno que nunca se lee en voz alta.

## Qué trae la v3 (nuevo)

- **Idiomas español e inglés**: toda la interfaz y Remy (escucha, habla y
  responde en el idioma elegido; comandos de voz en ambos). Se cambia en
  **Ajustes** o por voz: "habla inglés" / "speak Spanish". Español por
  defecto, queda guardado.
- **Temas**: **Negro y dorado** futurista (el de siempre) y **Azul neón**
  tecnológico, cada uno en **Oscuro** o **Claro**. Aplica a toda la
  pantalla: fondo, textos, botones, visor de Remy, Notas y Ajustes. Se
  aplica al instante y queda guardado. Por voz: "pon el tema azul",
  "modo claro", "modo oscuro", "dark mode", "light mode".
- **Botón ⚙ Ajustes** visible arriba a la derecha: idioma, tema,
  claro/oscuro, clave de OpenAI, saludo al abrir, probar voz y
  **Actualizaciones**.
- **Actualizaciones en línea**: en Ajustes > Actualizaciones ves tu
  versión instalada y tocas **Buscar actualización**. Si hay una versión
  nueva publicada en GitHub, aparece **Descargar e instalar**: se baja
  dentro de la app con progreso y Android te pide confirmar. Se instala
  encima, sin perder notas ni clave, y sin buscar el APK a mano ni por
  correo. También por voz: "busca actualización" / "check for updates".
  - **Paso que falta para que responda**: la app consulta la API pública
    de GitHub (`Roafx/Roa-Table-Home`, constante `GITHUB_REPO` arriba en
    `MainActivity.kt`). Si el repo es **privado**, GitHub responde 404 y
    la app dice "no se pudo revisar". Para que el update en línea
    funcione, el repo debe hacerse **público** (o cambiar la constante a
    un repo/URL pública). Sin tokens en el código, a propósito.
  - Cada push a `main` compila y publica una **Release automática** con
    tag `v<versionCode>` y el APK como asset (ver `build.yml.txt`; el
    workflow real `.github/workflows/build.yml` debe tener ese contenido,
    con permiso `contents: write`). Si se sube código sin subir el
    `versionCode`, la Release de ese tag se actualiza pero la app no lo
    verá como versión nueva: **subir versionCode en cada versión**.
  - La primera vez, Android puede pedir permitir que Roa Tablet Home
    instale actualizaciones: la app te abre ese permiso.

- **Pantalla de espera**: si no tocas la app por unos minutos (Ajustes:
  apagada, 1, 2, 3, 5 o 10 min; por defecto 3), entra una pantalla bonita
  con el tema elegido: ROA BARBER, el visor de Remy tranquilo, hora
  grande, fecha y clima. Tocas la pantalla y vuelve. Nunca entra en
  llamada. Sin precios en pantalla.
- **Contador de clientes del día**: botón **Clientes** con **+1 cliente**
  (monto opcional que pones tú, nunca precargado), total de clientes y
  total ganado hoy, e historial por día guardado en la tablet. Al cambiar
  el día, hoy empieza en cero solo y el historial se queda. Por voz:
  "suma un cliente" (puedes decir el monto: "suma un cliente de 40"),
  "cuántos clientes llevo hoy", "cuánto llevo hoy". Remy confirma
  hablando. Sin precios de servicios en pantalla.

- **Clientes con su corte guardado**: lista persistente nombre + corte/notas
  que pone Roa, agregar/buscar/ver/borrar con confirmación (botón
  **Clientes** > Mis clientes y su corte). Por voz: "guarda el cliente
  Juan, corte fade", "qué corte tiene Juan", "muéstrame mis clientes".
- **Recordatorios con alarma**: por voz ("recuérdame a las 3 que...",
  "en 20 minutos...") o en pantalla (Clientes > ⏰ Recordatorios, o
  Ajustes > Recordatorios). A la hora, Remy avisa **hablando** y en
  pantalla, con notificación con sonido. Lista de pendientes, borrar con
  confirmación, guardados persistentes, alarma con `AlarmManager`
  (exacta si el sistema lo permite; en Android 12+ Ajustes guía el
  permiso de alarma exacta).
  - **Límite honesto**: con la app abierta funciona completo. Con la app
    cerrada o la tablet dormida, Android moderno puede bloquear que la
    app se abra sola hablando; en ese caso llega la **notificación con
    sonido** y al tocarla Remy lo dice. En la Tab A con Android 10
    normalmente sí abre.

## Qué trae la v2

- **Núcleo/visor de IA futurista** dibujado con código (Canvas): formas
  angulares, visor tecnológico con ojos de energía que miran alrededor,
  HUD con segmentos girando, líneas de circuito con pulsos, partículas
  doradas, núcleo hexagonal pulsante y ecualizador de voz. Nada de emoji
  redondo, sin corona.
- **Modo llamada continuo**: tocas a Remy una vez y se
  queda en línea hablando corrido contigo: escucha → responde por voz →
  vuelve a escuchar sola, en bucle, hasta que tocas a Remy otra vez o dices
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
- Botones grandes, solo concepto barbería: **Citas**, **Agenda**,
  **Notas** y **Clientes**, todo dentro de la app. Sin Tienda ni Música.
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
3. Toca a **Remy** (el visor) y entran en llamada.

La clave se guarda solo en la tablet (SharedPreferences). No la mandes por
chat ni la subas al repo.

## Notas técnicas

- Kotlin, una sola Activity, sin AndroidX ni dependencias externas.
- `minSdk 26`, `targetSdk 29` (Android 10, el de la tablet),
  `compileSdk 34`, Gradle 8.7, AGP 8.5.2, JDK 17 en Actions.
- `versionCode 4`, `versionName "4.0"`.
- Voz: reconocimiento en español (`es-US`), respuesta con `gpt-4o-mini`,
  lectura con TextToSpeech en español. En modo llamada el micrófono se
  cierra mientras Remy habla y al salir de la app se cuelga solo.
- Citas/Agenda/Notas/Clientes/Recordatorios viven dentro de la app
  (JSON en SharedPreferences). Square/Google Calendar solo se abren si
  Roa lo pide explícito por voz ("abre Square").
