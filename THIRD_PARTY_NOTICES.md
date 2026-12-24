# Avisos de terceros

## Tipografias incluidas en la app

Ambas fuentes son variables (ejes de peso 100-900 / 100-800) y se distribuyen bajo la
licencia SIL Open Font License 1.1 (OFL-1.1): https://openfontlicense.org

| Fuente | Fichero en el repo | Copyright | Licencia | Origen |
|--------|--------------------|-----------|----------|--------|
| Inter | `app/src/main/res/font/inter_variable.ttf` | Copyright 2020 The Inter Project Authors (https://github.com/rsms/inter) | SIL OFL 1.1 | https://github.com/google/fonts/tree/main/ofl/inter (`Inter[opsz,wght].ttf`) |
| JetBrains Mono | `app/src/main/res/font/jetbrains_mono_variable.ttf` | Copyright 2020 The JetBrains Mono Project Authors (https://github.com/JetBrains/JetBrainsMono) | SIL OFL 1.1 | https://github.com/google/fonts/tree/main/ofl/jetbrainsmono (`JetBrainsMono[wght].ttf`) |

Texto completo de las licencias:

- Inter: https://github.com/google/fonts/blob/main/ofl/inter/OFL.txt
- JetBrains Mono: https://github.com/google/fonts/blob/main/ofl/jetbrainsmono/OFL.txt

Los ficheros se redistribuyen sin modificar. Las fuentes no se venden por separado.

## Direcciones de centralitas (opendbc)

Los nombres «Posible…» del auto-escaneo (`app/src/main/kotlin/com/myhealthappcar/diag/HondaEcuNames.kt`) usan las
direcciones de diagnóstico de 29 bits que opendbc asocia a cada tipo de centralita en **otros** modelos Honda
(`opendbc/car/honda/values.py` y `opendbc/car/honda/fingerprints.py`). No se incluye código de opendbc y ninguna
dirección está confirmada para este coche.

- Proyecto: https://github.com/commaai/opendbc
- Commit: `dfc2b59919384371df3ae7fcd931f86515ea9c77`
- Licencia MIT: https://github.com/commaai/opendbc/blob/dfc2b59919384371df3ae7fcd931f86515ea9c77/LICENSE
- Copyright (c) 2020, Comma.ai, Inc.

## Lecturas propias de Honda (OBDb)

`obd/src/main/kotlin/com/myhealthappcar/obd/HondaReads.kt` toma de OBDb qué identificador pedir a qué centralita. Se han
seleccionado 24 y no se incluyen sus fórmulas. Ninguno está confirmado para un Jazz de 2026.

- Proyectos: https://github.com/OBDb/Honda-Jazz y https://github.com/OBDb/Honda-CR-V-Hybrid (leídos el 24-12-2026)
- Licencia CC BY-SA 4.0: https://creativecommons.org/licenses/by-sa/4.0/
