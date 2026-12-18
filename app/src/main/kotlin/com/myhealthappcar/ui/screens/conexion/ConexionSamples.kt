package com.myhealthappcar.ui.screens.conexion

import com.myhealthappcar.ui.model.AdapterRow
import com.myhealthappcar.ui.model.AdapterTransport
import com.myhealthappcar.ui.model.ConexionUiState
import com.myhealthappcar.ui.model.ConnectionChip
import com.myhealthappcar.ui.model.ConnectionDetail
import com.myhealthappcar.ui.model.ConnectionStatus
import com.myhealthappcar.ui.model.DemoBanner
import com.myhealthappcar.ui.model.TopBarState

/**
 * **Datos de muestra del diseño, no datos reales.** Reproduce el estado inicial de `design_conexion.html`
 * (adaptadores del mock, direcciones abreviadas, «ISO 15765-4 CAN», «ELM327 v2.3», «hoy 10:24»...) para la vista previa
 * y para el modo «vista previa de diseño», donde se compara la pantalla con el navegador. Nada de esto sale de un
 * adaptador ni de un coche.
 */
fun designSampleConexion(): ConexionUiState = ConexionUiState(
    topBar = TopBarState(
        connection = ConnectionChip(label = "OBD · BT", status = ConnectionStatus.CONECTADO),
        banner = DemoBanner(visible = true, text = "MODO DEMO · datos simulados", vehicleLabel = "Híbrido 1.5 eCVT"),
    ),
    demoMode = true,
    permissionNeeded = true,
    searching = false,
    adapters = listOf(
        AdapterRow(
            id = "d1",
            name = "OBDLink MX+",
            shortAddress = "00:1D:A5…98:8B",
            transport = AdapterTransport.BLE,
            probableObd = true,
            selected = true,
        ),
        AdapterRow(
            id = "d2",
            name = "Vgate iCar Pro",
            shortAddress = "66:1E:11…4C:02",
            transport = AdapterTransport.BLE,
            probableObd = true,
            selected = false,
        ),
        AdapterRow(
            id = "d3",
            name = "OBDII",
            shortAddress = "AA:BB:CC…11:22",
            transport = AdapterTransport.CLASICO,
            probableObd = true,
            selected = false,
        ),
    ),
    status = ConnectionStatus.CONECTADO,
    details = listOf(
        ConnectionDetail(label = "Estado", value = "Conectado", isStatus = true),
        ConnectionDetail(label = "Protocolo detectado", value = "ISO 15765-4 CAN"),
        ConnectionDetail(label = "Versión del adaptador", value = "ELM327 v2.3"),
        ConnectionDetail(label = "Último contacto", value = "hoy 10:24"),
    ),
    canConnect = true,
)

/**
 * **Datos de muestra del diseño, no datos reales.** Estado «desconectado» que pinta el script del HTML
 * (`updateStatusUI` con `isConnected = false`) con el modo demo apagado y la lista de adaptadores vacía.
 */
fun designSampleConexionDesconectado(): ConexionUiState {
    val connected = designSampleConexion()
    return connected.copy(
        topBar = TopBarState(
            connection = ConnectionChip(label = "OBD · Off", status = ConnectionStatus.DESCONECTADO),
            banner = connected.topBar.banner.copy(visible = false),
        ),
        demoMode = false,
        permissionNeeded = false,
        adapters = emptyList(),
        status = ConnectionStatus.DESCONECTADO,
        details = listOf(
            ConnectionDetail(label = "Estado", value = "Desconectado", isStatus = true),
            ConnectionDetail(label = "Protocolo detectado", value = "—"),
            ConnectionDetail(label = "Versión del adaptador", value = "—"),
            ConnectionDetail(label = "Último contacto", value = "—"),
        ),
        canConnect = false,
    )
}
