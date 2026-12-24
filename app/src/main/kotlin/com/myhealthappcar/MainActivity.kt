package com.myhealthappcar

import android.content.pm.ApplicationInfo
import android.graphics.Color
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import com.myhealthappcar.ui.AppRoot
import com.myhealthappcar.ui.DesignPreviewRoot
import com.myhealthappcar.ui.HealthViewModel

class MainActivity : ComponentActivity() {
    private val viewModel: HealthViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val preview = designPreviewScreen()
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(Color.TRANSPARENT),
        )
        if (selfTestRequested()) viewModel.startSelfTest()
        setContent {
            if (preview != null) DesignPreviewRoot(screen = preview) else AppRoot(viewModel)
        }
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus && designPreviewScreen() != null) {
            // Para comparar con el diseno de 390x844 sin barras del sistema.
            WindowCompat.getInsetsController(window, window.decorView).hide(WindowInsetsCompat.Type.systemBars())
        }
    }

    /**
     * Solo en builds depurables: `--es design_preview resumen|escaneo|envivo|fallos|conexion` muestra esa pantalla con
     * los datos de muestra del diseno (para verificar la fidelidad). En la app de uso normal no hace nada.
     */
    private fun designPreviewScreen(): String? {
        val debuggable = applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE != 0
        return if (debuggable) intent.getStringExtra(EXTRA_DESIGN_PREVIEW) else null
    }

    /** Solo en builds depurables: `--ez trip_selftest true` graba un viaje simulado que nunca se envia. */
    private fun selfTestRequested(): Boolean {
        val debuggable = applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE != 0
        return debuggable && intent.getBooleanExtra(EXTRA_TRIP_SELFTEST, false)
    }

    private companion object {
        const val EXTRA_TRIP_SELFTEST = "trip_selftest"
        const val EXTRA_DESIGN_PREVIEW = "design_preview"
    }
}
