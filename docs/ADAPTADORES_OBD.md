# Adaptadores OBD-II para el Honda Jazz e:HEV (app Android propia, ELM327 por Bluetooth)

Investigación del 2026-12-18. Solo se citan páginas realmente abiertas (números `[n]` en "Fuentes"). "no confirmado" = ninguna fuente abierta lo afirma.

**Actualizado el 2026-12-19:** se añade la decisión tomada (sección 4), la advertencia del manual del coche y la primera prueba en el Jazz (sección 3), un aviso previo a enchufar (sección 5) y las fuentes [28]–[35]. [28] es el texto de un anuncio que pegó el usuario, no una página abierta por la extensión.

**Actualizado el 2026-12-24:** resultado de la primera prueba de la 2S con esta app en el Jazz (sección 3): conecta por Bluetooth clásico y el coche usa CAN de 29 bits a 500 kbit/s.

## 0. Dos correcciones al enunciado
- **Generación:** no hay confirmación de una 5.ª generación; se trata como el Jazz e:HEV actual (en España solo se vende la versión híbrida de 122 CV) [26].
- **"Chip PIC18F25K80 = genuino" no es una prueba fiable.** El autor de Car Scanner dice que el tipo de chip y el número de versión no sirven, porque los falsificadores los copian [10]. Un clon documentado se anuncia "V2.1" con un único chip sin marcar [22]. La autenticidad se comprueba por comportamiento (sección 5).

## 1. Evidencia sobre clones
- Elm Electronics nunca publicó una v1.5; todo adaptador que diga v1.5 es clon. Los clones pueden replicar el microcódigo v1.4 con sus fallos conocidos. La página de Wikipedia está marcada como "necesita más citas" [23].
- Teardown de un clon "v1.5": sin PIC, firmware reescrito para ARM, solo parte de los pines conectados, responde `?` a `ATS0`, `ATAT1`, `ATSTT3A`, `ATAL`; falló en el coche del autor y en varias apps [25].
- Clones en el foro de FORScan: faltan la mitad de los comandos AT, se cuelgan con respuestas largas (solo en modelos Bluetooth) y fallan con algunos protocolos [24].
- Car Scanner: "hay muchos más adaptadores malos que buenos"; pueden perder o distorsionar datos o fijarse a una sola dirección ECU [10].
- Honda híbrido: con adaptadores baratos de buffer corto, Car Scanner da "BUFFER OVERFLOW" y no lee las PIDs de alto voltaje (BAFX, Viecar y otro "ELM" genérico en un Honda Clarity PHEV) [11].
- Evidencia de buffer: la hoja de datos STN2120 declara "compatibilidad total con el juego AT del ELM327" y "large message buffer" (sin cifra) [27]. Car Scanner dice que el CX tiene "large memory buffer" [10].

## 2. Comparativa
Precios en EUR = referencia UE (Amazon.de Marketplace vía heise Preisvergleich, 18-12-2026), NO Amazon.es: la página de Amazon.es devolvió error 503 y su precio es no confirmado. Pueden haber subido desde la captura. Excepción: el anuncio de la 2S en Amazon.es se conoce por el texto que pegó el usuario (39,39 EUR, 18-12-2026) [28].

| Modelo | Bluetooth (Android) | Precio aprox. (fuente, fecha) | Honda/híbrido según fabricante | Pros / contras |
|---|---|---|---|---|
| **OBDLink CX** | **Solo BLE 5.1; no Classic** [2]. Android sí [1] | ~99,95 EUR (Amazon.de Marketplace, heise 18-12-2026 [15]); 79,95 USD fabricante [1] | Honda: no confirmado. FAQ genérico: híbridos/EV solo con app OEM específica; lista Car Scanner ELM OBD2 entre las apps híbrido/EV [3] | + Único con GATT documentado (FFF0/FFF1/FFF2) [2]; familia STN [2][27]; buffer grande [10]. − Solo BLE: la app debe negociar MTU (máx. 247) y trocear escrituras [2]; vinculación solo en los 5 min tras enchufar [2]; reportados problemas de emparejado en coches con botón de arranque [8]; pocas apps de terceros (~5) [8]; el más caro tras el MX+ |
| **OBDLink MX+** | **Classic (Bluetooth 3.0)** [3][4][5]. Android sí [5] | 139,95 USD [5]; EUR no confirmado | Complemento "Honda, Acura" exclusivo del MX+, pero "principalmente para vehículos vendidos en Norteamérica" [6][7]; para un Jazz de España: no confirmado | + SPP simple en Android; 18+ apps de terceros [8]; recomendado por Car Scanner [10]. − Precio alto; la ventaja Honda no está demostrada fuera de EE. UU. |
| **Vgate iCar Pro BLE 4.0** | Dual (chips BT 2.0 y 4.0) según Car Scanner [10]; heise lo rotula "Bluetooth 4.0 (BLE)" [16] | ~36,69 EUR (Amazon.de Marketplace, heise 18-12-2026 [16]) | no confirmado | + Único con prueba en un Honda híbrido: funcionó con Car Scanner y leyó capacidad de batería (Clarity PHEV) [11]. − Firmware ≥ v4.1.02 (Car Scanner) [10]; duerme a ~30 min sin actividad CAN y hay que reenchufar [11]; Car Scanner dice que la 2S lo sustituye [10] |
| **Vgate iCar Pro 2S** | Bluetooth 5.2; en Android se empareja en Ajustes con PIN 1234 ("Android-Vlink") y en iOS directo desde la app [14]: dual, **confirmado por observación** (2026-12-24): el móvil ve «Android-Vlink» como clásico y «IOS-Vlink» como BLE | ~39,39 EUR (Amazon.de Marketplace, heise 17/18-12-2026 [17]); 37,99 USD en Vgate [14]; **39,39 EUR en Amazon.es** (vendido por VgateDirect, envío gratis, devolución gratis hasta 2027-02-06, todo según el anuncio) [28]; 41,67 EUR en eBay.es con 30 días de devolución [29] | Su web dice que el auto-despertar admite híbridos y EV [14]; el anuncio de Amazon.es añade 34 mA en uso y 3 mA dormida [28]; Honda: no mencionado | + Recomendada por Car Scanner sobre la BLE [10]; **probada con esta app en el Jazz e:HEV 2026** por Bluetooth clásico (2026-12-24, sección 3). − Sin pruebas publicadas en Honda híbrido; la web exhibe afirmaciones sin respaldo ("3 Mbps", "todos los protocolos") [14] |
| **Vgate vLinker MC** | Tipo de Bluetooth: no confirmado con una fuente abierta (un anuncio de Amazon.es visto en una búsqueda lo daba como Bluetooth 3.0 clásico, solo Android y Windows; sin verificar) | no confirmado | **Probado por el propietario en su Jazz e:HEV 2026** con Torque y Car Scanner, sin problemas al conducir (testimonio, 2026-12-19; no se anotó qué datos mostró) | + Único adaptador con una prueba en este coche. − Es un testimonio, no una fuente publicada; no cubre días de uso ni la batería de 12 V |
| **Vgate vLinker MC+** | Android: empareja "vLinker MC" (no "MC+") con PIN 1234 y iOS por BLE en la app [12]; el FAQ la describe como base BT 3.0 con soporte iOS [13]: dual **inferido**. Car Scanner la etiqueta "Bluetooth LE" [10] | 66,99 USD [12]; EUR no confirmado | Honda/híbrido: no mencionado [12] | + Declara AT de ELM327 y ST de STN [12]; chip propio V-LINK01 [13]. − Más cara que la iCar Pro sin ventaja demostrada aquí; firmwares antiguos con fallos [10] |
| **Veepeak OBDCheck BLE+** | Dual: Android por Ajustes con PIN 1234, iOS por BLE [19][20]; "dual-mode (BLE + Classic/SPP)" y AT v2.2 [9] (fuente secundaria) | ~39,09 EUR (Amazon.de Marketplace, heise 18-12-2026 [18]); ~41,99 USD [9] | Honda: no mencionado; avisa de que la mayoría de EV/PHEV no siguen OBD-II estándar [19] | + Barato, dual. − Sin pruebas independientes en Honda híbrido; Car Scanner no lo menciona [10]. La **OBDCheck BLE** (solo BLE, AT v1.4 según [9]) es peor: evitar |
| **Carista (EVO)** | Tipo de Bluetooth: no confirmado [21] | Pack con 12 meses PRO: 50 GBP [21]; EUR no confirmado | Pantalla con icono Honda, pero el FAQ no lista Honda [21] | − Uso con apps de terceros (AT) no confirmado; modelo de suscripción. **Descartado** |

No verificados con fuente primaria: vLinker FS/MS/BM+ (Car Scanner los orienta a iOS/MFi [10]); no se incluyen. UUIDs GATT de Vgate/Veepeak: no confirmado (la app debe descubrirlos).
**Implicación para la app:** soportar **SPP (Classic) y BLE GATT**. El autor de Car Scanner prefiere Classic en Android por velocidad y fiabilidad [10]; el CX obliga a BLE [2].

## 3. Qué puede y qué no puede leer un adaptador ELM327 genérico en un Honda híbrido
- **Alcanza con fiabilidad:** datos estándar OBD-II motor/emisiones. ELM327 soporta ISO 15765-4 CAN 11/29 bits a 250/500 kbit/s [23]. **El Jazz e:HEV 2026 probado usa CAN de 29 bits a 500 kbit/s** (protocolo 7 del ELM327; leído del coche el 2026-12-24).
- **Módulos fuera de motor (ABS, SRS, TPMS, carrocería):** requieren diagnóstico mejorado, fuera de lo estándar SAE. OBDLink lo vende como complementos OEM, y solo cubre coches con marca en su PDF de cobertura "OEM DTCs", principalmente de Norteamérica [6][7]. Para el Jazz de España: no confirmado.
- **Híbrido/EV:** OBDLink funciona con híbridos "solo con app OEM específica" [3]; Veepeak dice que la mayoría de EV/PHEV no siguen OBD-II estándar y recomienda Car Scanner con perfil de vehículo [19].
- **Honda híbrido, lo único documentado (Clarity PHEV, no Jazz):** el perfil "Honda hybrid" de Car Scanner muestra más PIDs de alto voltaje, pero no todas funcionan en el Clarity, y los adaptadores con buffer corto fallan [11].
- **Jazz GR:** no hay confirmación específica para el Jazz GR de PIDs de batería, módulos mejorados ni pasarela.
- **Primera prueba en este coche (testimonio, 2026-12-19):** un vLinker MC conectó con Torque y Car Scanner en el Jazz e:HEV 2026 del propietario y condujeron un rato sin problemas. No se anotó qué datos mostraron ni cómo despierta el adaptador; no prueba la 2S ni nuestra app.
- **Prueba de la 2S con esta app en este coche (2026-12-24):**
  - Funciona: emparejar «Android-Vlink» en Ajustes, conectar por Bluetooth clásico (SPP) y leer datos estándar. La app mostró protocolo «ISO 15765-4 (CAN 29/500)», versión «ELM327 v2.3», temperatura del refrigerante y batería híbrida (PID `5B`: 72 %). El número de versión no prueba qué chip lleva [10].
  - Fallos encontrados en la app, no en el adaptador: no entendía las cabeceras de 29 bits al conectar, y el auto-escaneo solo sabía usar direcciones de 11 bits.
  - Sin probar todavía en el coche: auto-escaneo de 29 bits, lectura del VIN, transporte BLE («IOS-Vlink») y despertar tras una noche aparcado.
- **Otro Honda e:HEV (Step WGN japonés, proyecto de aficionado):** su README dice que la comunicación ELM por BLE es estable, que el PID estándar `5B` es la carga restante de la batería híbrida y que el `9A` son datos del sistema híbrido [31]. Nuestra app ya lee `5B`; para el Jazz: no confirmado.
- **Manual del propietario del Jazz HEV [30]:** no indica el protocolo OBD ni dónde está el puerto (sin coincidencias de «protocolo» ni «CAN» en sus 670 páginas). Su única mención al puerto (página impresa 568) dice que está pensado para equipos de diagnóstico de Honda o aprobados por Honda y que otros dispositivos pueden afectar a los sistemas electrónicos, con posible avería o descarga de la batería. No nombra adaptadores Bluetooth ni relaciona el puerto con la garantía (sus pocas menciones a la garantía tratan de otros temas: aplicaciones del móvil, aceite de transmisión, VIN).
- **Posición del puerto en el Jazz actual:** en el Jazz e:HEV 2026 del propietario, bajo el salpicadero, junto a la palanca con el icono de un coche (foto suya, 2026-12-24). Fuentes previas: un vídeo de 16 s de un Jazz de 2022 lo muestra bajo el salpicadero, junto a los pedales [32], y fotos de usuarios lo sitúan sobre el reposapiés [33]; ninguno es un e:HEV de 2026.

## 4. Recomendación
- **Principal: OBDLink CX (~99,95 EUR, referencia Amazon.de)**. Criterios: (a) único con transporte BLE documentado para app propia [2]; (b) familia STN, compatible con AT de ELM327 [27] y buffer grande [10]; (c) precio razonable. Coste: solo BLE, MTU/troceo y vinculación en los 5 min.
- **Económica: Vgate iCar Pro BLE 4.0 (~36,69 EUR)**, por ser la única con prueba en un Honda híbrido (aunque Clarity) [11]; comprar al vendedor oficial y actualizar firmware. Alternativa casi igual: iCar Pro 2S (~39,39 EUR) [10][14], sin pruebas en Honda.
- **Decisión tomada (2026-12-19): Vgate iCar Pro 2S, comprada en Amazon.es por 39,39 EUR [28].** Se eligió por precio, por la devolución gratis (hasta 2027-02-06 según el anuncio [28]) y por la garantía legal de 2 años en la UE [34]: permiten probarla en el coche y devolverla si falla. El CX («Principal», arriba) queda como alternativa si la 2S no pasa las pruebas. La prueba del 2026-12-24 (sección 3) confirma que conecta y lee datos estándar. Riesgos abiertos: sin prueba publicada en Honda híbrido; el despertar automático es afirmación de la tienda [28] y en un Honda híbrido el iCar Pro se dormía a los 30 min sin actividad CAN [11]; el transporte BLE de la app no se ha probado con hardware real.
- No elegir el MX+ por Honda: la ventaja es para Norteamérica [6]. Descartados: Carista y los clones genéricos.
- Qué cambia la elección: si la app solo hará SPP y se puede pagar más, MX+ (Classic, 139,95 USD).

## 5. Checklist para el comprador
**Detectar un clon**
- Rechazar: precio < 10, "mini" en el nombre, MAC que empieza por 11:22:33 o 00:00:00 [10]; marca KONNWEI/KUULAA/"Micro Mechanic" [10].
- `ATI` que responda "v1.5" = clon seguro [23][25]; "v2.1" no prueba nada [10][22].
- Comprar a la tienda oficial del fabricante (en heise aparecen "vLinker Direct" y "VgateDirect" para Vgate [16][17]), con devolución fácil [22], y probar dentro del plazo.
- Terminal Bluetooth: `ATZ`, `ATI`, luego `ATS0`, `ATAT1`, `ATST32`, `ATAL`, `ATCF700`, `ATCMF00`; cualquier `?` apunta a clon [24][25].

**Antes de enchufar**
- Consultar en un concesionario Honda si conectar un lector OBD de terceros, de solo lectura, afecta a la garantía: el manual solo prevé en el puerto equipos de Honda o aprobados por Honda [30]. Respuesta: pendiente.
- Si el coche va a estar parado más de una semana, desenchufarlo: con el sueño desactivado, un iCar Pro consume ~50 mA siempre, según un resumen de búsqueda sobre el proyecto Clarity PHEV [35]; la cifra no se comprobó en el propio PDF, que solo se vio en capturas.

**Probar con nuestra app (procedimiento sugerido, no de las fuentes)**
1. Contacto/READY puesto. `ATZ`, `ATI`, `AT@1`, `ATSP0`, `0100`, `ATDPN`; luego `ATH1`, `0100`/`0120`/`0140` (bitmaps de PIDs soportados).
2. `0902` (VIN, respuesta multitrama): prueba buffer y control de flujo. `03` (DTC). En STN: `STI`.
3. Perfil "Honda hybrid" de Car Scanner como referencia: si allí no hay BUFFER OVERFLOW [11] y en nuestra app sí, el fallo es de la app.
4. Registrar tiempos y errores (`NO DATA`, `BUFFER FULL`, `?`) durante 10 min con motor en marcha y apagado.
5. CX: emparejar en los 5 min tras enchufar, PIN 123456, pedir MTU 512, esperar la respuesta de cada escritura [2].
6. iCar Pro: sleep tras ~30 min [11]; Veepeak: no dejar enchufado más de una semana parado [19].
7. Si hay un vLinker MC a mano (único probado en este Jazz), probar antes la app con él por SPP: sirve para separar un fallo de la app de uno del adaptador.

## 6. Fuentes (35; abiertas el 2026-12-18 salvo [28], que es texto pegado por el usuario; [35] solo se vio en capturas)
1. https://www.obdlink.com/products/obdlink-cx/
2. https://support.obdlink.com/support/solutions/articles/43000746707-obdlink-cx-adapter-notes
3. https://www.obdlink.com/faq/
4. https://support.obdlink.com/support/solutions/articles/43000713351
5. https://www.obdlink.com/products/obdlink-mxp/
6. https://support.obdlink.com/support/solutions/articles/43000711154
7. https://support.obdlink.com/support/solutions/articles/43000713278
8. https://obdadvisor.com/obdlink-cx-review/
9. https://obdadvisor.com/veepeak-ble-vs-ble-plus/
10. https://www.carscanner.info/?p=40
11. https://www.insideevsforum.com/community/goto/post?id=123872
12. https://vgatemall.com/products-detail/i-5/
13. https://vgatemall.com/faq?page=4
14. https://vgatemall.com/products-detail/i-80
15. https://preisvergleich.heise.de/obdlink-cx-431101-a3338734.html?va=b
16. https://preisvergleich.heise.de/vgate-icar-pro-ble-4-0-a3638232.html?va=b
17. https://preisvergleich.heise.de/vgate-icar-pro-2s-a3638240.html
18. https://preisvergleich.heise.de/veepeak-obdcheck-ble-a3675383.html
19. https://veepeak.com/pages/obdcheck-ble-plus
20. https://veepeak.com/pages/instructions-for-using-car-scanner-with-obdcheck-bleplus-on-android
21. https://carista.com
22. https://www.cnx-software.com/2022/08/27/beware-of-fake-elm327-obd-ii-bluetooth-adapters/
23. https://en.wikipedia.org/wiki/ELM327
24. https://forum.forscan.org/viewtopic.php?p=5601
25. https://transparentcar.blogspot.com/2021/04/counterfeit-arm-elm327-is-worse-than.html
26. https://es.motor1.com/news/772270/honda-jazz-2026-hybrid-precio/
27. https://www.scantool.net/scantool/downloads/206/stn2120-ds.pdf
28. https://www.amazon.es/dp/B0D4Y77CYX (texto del anuncio pegado por el usuario; la extensión de Chrome no tiene acceso a Amazon.es)
29. https://www.ebay.es/itm/387396415592
30. https://www.honda.es/content/dam/local/spain/cars/owners/manuals/jazz/35TZA650_26YM%20Jazz%20HEV%20OM_TEXT_ES_0825_web.pdf (manual del propietario del Jazz HEV; texto extraído de las 670 páginas; la página impresa 568 es la 570 del PDF)
31. https://github.com/papataku/honda_ehev_analyzer
32. https://www.youtube.com/watch?v=YzPh3TRYM00
33. https://www.klavkarr.com/location-plug-connector-obd/Honda-jazz-4
34. https://europa.eu/youreurope/citizens/consumers/shopping/guarantees/index_es.htm
35. https://clarity-phev.github.io/Battery-Capacity-Read/ELM_Adapter_Specifics.pdf
