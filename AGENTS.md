# AGENTS.md — MyHealthAppCar

## Resumen
App Android nativa (Kotlin + Jetpack Compose) que muestra la salud de un Honda Jazz 1.5 i-MMD Hybrid (2026) como
lo haría un taller: resumen con puntuación, auto-escaneo de centralitas, datos en vivo y códigos de fallo.
Se instala por sideload en un Google Pixel. **Solo lectura**: nunca borra códigos ni escribe en el coche.

Hay dos modos:
- **Demo** (por defecto): usa `SimulatedElmTransport`; todo dato es inventado y la UI lo rotula
  «MODO DEMO · DATOS SIMULADOS».
- **Real**: adaptador OBD-II ELM327/STN por Bluetooth (BLE o SPP clásico). OBD estándar llega al motor/emisiones;
  ABS, airbags y carrocería de Honda NO están verificados y se muestran como «sin datos»/«no verificado».

## Archivos clave
- `obd/` — librería Kotlin/JVM pura (sin Android): `ObdClient` (ELM327 + OBD-II + UDS 0x19 solo lectura),
  `ObdTransport`, parsers, `PidTable`, `SimulatedElmTransport`. Tests JUnit.
- `app/.../data/bluetooth/` — transportes BLE (GATT) y SPP, escáner y permisos.
- `app/.../diag/` — lógica: `HealthModel` (puntuación orientativa documentada en su KDoc), `DiagnosticsSession`,
  `LiveTracker`.
- `app/.../ui/AutoScan.kt` — el auto-escaneo que la app hace sola en cada viaje: a pasos cortos dentro de la lectura en
  vivo, solo con el coche parado, y sigue donde iba tras cada parada o reconexión.
- `app/.../ui/CodesReview.kt` — el repaso posterior de los códigos de cada centralita, con las mismas reglas: solo repite
  peticiones que el auto-escaneo ya hizo y no insiste a la que no los da.
- `app/.../ui/TripLoop.kt` — reconexión y final del viaje: `CarContact` decide cuándo el coche está apagado.
- `app/.../telemetry/` — registro de los viajes reales: graba en el móvil (`TripStore`), servicio en primer plano
  (`TripService`) con ubicación y satélites (`LocationRecorder`) y sensores, batería y red del móvil (`PhoneRecorder`;
  sin micrófono, cámara ni redes o aparatos de alrededor), y envío al servidor del usuario (`TelemetryUploader`). El modo demo nunca se graba ni se
  envía; la dirección y el token del servidor se pegan en la app y nunca van en el repo.
- `app/.../ui/model/UiModels.kt` — contrato de estado entre ViewModel y pantallas (las pantallas no conocen OBD).
- `app/.../ui/theme/Tokens.kt` — tokens de diseño (colores, radios, tipografías) copiados del diseño de Juice.
- `app/.../ui/screens/*` — pantallas Compose (Resumen, Escaneo, En vivo, Fallos, Conexión).
- `docs/ADAPTADORES_OBD.md` — qué adaptador comprar y por qué (con fuentes y lo no verificado).
- `gradle/libs.versions.toml` — versiones (solo estables, verificadas en Google Maven / Maven Central).

## Comandos de validación
```powershell
./gradlew :obd:test                       # protocolo OBD
./gradlew :app:testDebugUnitTest          # lógica de la app
./gradlew :app:assembleDebug              # APK en app/build/outputs/apk/debug/
./gradlew :app:lintDebug                  # lint (warnings = errores)
./gradlew :app:assembleRelease            # APK con R8 (firmado con la clave de debug local)
```
Requiere JDK 21 (`JAVA_HOME`), Android SDK (`local.properties` con `sdk.dir`, no se versiona) y
compileSdk 37.2 (AGP lo descarga si hay licencias aceptadas).

## Guardarraíles
- **Cero warnings**: Kotlin con `allWarningsAsErrors`, lint con `warningsAsErrors`. No se silencia con `@Suppress`
  salvo causa justificada en comentario.
- **Solo lectura**: toda petición al coche pasa por `ReadOnlyGuard` (solo `01 xx`, `09 xx`, `03`, `07`, `0A`,
  `19 02 FF`, `19 02 0D`, `3E 00` y los 24 `22 xx xx` de `HondaReads`, de OBDb y sin verificar en este coche: se guardan en
  bruto, se estrenan con el coche parado y los de frenos nunca se piden en marcha; y `22 F1 81` y `22 F1 12` de
  `EcuIdentification`, la referencia de pieza, sin el VIN ni el número de serie). El auto-escaneo automático
  del viaje solo empieza cada paso (8 direcciones, los códigos de una centralita o su referencia) justo después de leer 0 km/h; el que se
  pide a mano no mira la velocidad. `03` y `07` se mandan también a una sola centralita cuando rechaza el `19` con
  `serviceNotSupported`. No abrir otras sesiones (`10 xx`) ni añadir servicios de escritura/borrado.
- **Nada inventado**: ni descripciones de códigos DTC de memoria (solo decodificación estructural), ni PIDs de
  Honda sin fuente. Lo que no se ha podido verificar se muestra como «—», «sin datos» o «no verificado».
  Los datos del modo demo se rotulan siempre como simulados.
- **Fidelidad al diseño** (Juice, variante 2 + pantalla Conexión): los tokens de `Tokens.kt` son la fuente de
  verdad; no cambiar colores/radios/tamaños «a ojo».
- **Repo público**: no subir PDFs, vídeos ni datos personales (NIF, dirección, IBAN, VIN real, matrícula).
  El VIN se lee del coche en ejecución, nunca se escribe en el código.
- Textos visibles en `res/values/strings_*.xml` (español de España); en Compose no hay literales sueltos.
- Versiones: no usar alpha/beta/RC. AGP 9 trae Kotlin integrado (no aplicar `kotlin.android`).

## Definición de hecho
1. `assembleDebug`, `testDebugUnitTest`, `:obd:test` y `lintDebug` en verde con 0 warnings.
2. Pantallas verificadas en emulador contra el diseño (capturas 390×844).
3. Sin datos personales en el diff (`git diff --stat` revisado).
4. PR con cuatro bloques: qué, por qué, cómo se probó y pendiente.

## Convenciones
Commits convencionales (`feat:`, `fix:`, `docs:`, `test:`, `chore:`). Una rama por tarea desde `main`.
Una tarea, una sesión: el traspaso es el issue y el PR, no el chat.
