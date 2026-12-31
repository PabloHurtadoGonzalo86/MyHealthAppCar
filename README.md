# MyHealthAppCar

App Android (Kotlin + Jetpack Compose) para ver la salud de un **Honda Jazz 1.5 i-MMD Hybrid** como en un taller:
resumen con puntuación, auto-escaneo de centralitas, datos en vivo y códigos de fallo.

> **Solo lectura.** La app nunca borra códigos ni escribe en el coche.

## Qué hace y qué no (límites honestos)

- Android Auto **no** da acceso a las centralitas del coche. Para diagnosticar hace falta un adaptador **OBD-II
  ELM327/STN por Bluetooth** conectado al puerto OBD. Ver [`docs/ADAPTADORES_OBD.md`](docs/ADAPTADORES_OBD.md).
- Con OBD-II estándar se leen: PIDs soportados, datos en vivo, estado de monitores (readiness), códigos
  almacenados/pendientes/permanentes y VIN. Además se sondean los identificadores CAN (de 11 o de 29 bits, según el coche) para descubrir centralitas
  y se lee su lista de códigos por UDS (0x19) solo donde contestan. A la que dice que no tiene ese servicio se le piden,
  solo a ella, los códigos almacenados y pendientes de OBD (03 y 07). Si tampoco los da, pone «No da códigos»; si contesta
  que no hay ninguno, «Sin códigos OBD», que no es una lista completa. En ninguno de los dos casos se da por sana.
- En cada viaje real por CAN de 29 bits ese auto-escaneo se hace **solo**, una vez y únicamente con el coche parado: si
  arrancas se queda en pausa y sigue en la siguiente parada. En «Conexión» se ve cómo va. El botón sigue ahí para repetirlo.
- Una vez hecho, los **códigos de cada centralita se vuelven a leer** cada 10 minutos o, si vas en marcha, en la primera parada
  después: así se ve un fallo de frenos, dirección o airbags que aparezca durante el viaje. Un fallo nuevo sale en pantalla
  en cuanto se lee. Si una centralita no contesta se queda su lectura anterior, y la hora del escaneo no avanza.
- En CAN de 29 bits, el auto-escaneo pregunta también a cada centralita su **referencia de pieza** (`22 F1 81` y, si no la
  da, `22 F1 12`: los identificadores que usa opendbc con otros Honda; sin verificar en este coche). Si contesta con texto,
  se ve en «Escaneo» y en el informe. Nunca se pide el VIN ni el número de serie de la centralita por esta vía.
- El viaje **termina solo** si el coche deja de contestar: a los 5 minutos si estaba parado (lo normal es que lo hayas
  apagado) y a los 10 si iba en marcha (lo normal es un corte del Bluetooth). Para grabar otro hay que volver a conectar.
- Las centralitas propietarias de Honda (ABS, airbags, carrocería, híbrido) **no están verificadas**: la app las
  muestra como «sin datos» / «no verificado» en lugar de darlas por sanas.
- No hay tabla de descripciones de códigos DTC escrita de memoria: se muestra el código decodificado
  estructuralmente (sistema, genérico/fabricante) y «sin descripción verificada».
- Las tarjetas de sistemas (Motor, Transmisión, Emisiones, Batería híbrida) se derivan **solo de los códigos
  OBD-II genéricos** (modos 03/07/0A, agrupados por rango SAE J2012) y de los PIDs estándar. «OK» / «0 fallos»
  significa «ninguna anomalía en esos datos estándar», **no** una prueba de la centralita propietaria; no hay
  umbrales validados para valores como la batería híbrida. La puntuación 0–100 es orientativa (fórmula en `HealthModel`).
- **Modo demo** (por defecto, sin adaptador): datos simulados, siempre rotulados «MODO DEMO · DATOS SIMULADOS».

## Compilar e instalar

Requisitos: JDK 21, Android SDK (con `local.properties` → `sdk.dir=...`).

```powershell
./gradlew :app:assembleDebug
# APK: app/build/outputs/apk/debug/app-debug.apk
adb install -r app/build/outputs/apk/debug/app-debug.apk
```

En el móvil: activar «Instalar apps desconocidas» para la fuente desde la que se abra el APK.
Para usar el adaptador, conceder el permiso de dispositivos cercanos (Bluetooth) cuando la app lo pida.

## Estructura

| Carpeta | Contenido |
| --- | --- |
| `obd/` | Librería Kotlin/JVM: cliente ELM327/OBD-II/UDS de solo lectura, simulador y tests |
| `app/` | App Compose: pantallas, tokens de diseño, Bluetooth, ViewModel |
| `docs/` | Guía de adaptadores OBD con fuentes |

Normas del proyecto y comandos de validación: [`AGENTS.md`](AGENTS.md).

## Diseño

La interfaz sigue el diseño generado con Juice (variante «Diagnóstico OBD2» y pantalla «Conexión»); los tokens están en
`app/src/main/kotlin/com/myhealthappcar/ui/theme/Tokens.kt`. Tipografías Inter y JetBrains Mono (licencia OFL, ver
`THIRD_PARTY_NOTICES.md`).
