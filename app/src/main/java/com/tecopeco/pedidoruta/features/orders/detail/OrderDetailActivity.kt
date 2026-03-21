package com.tecopeco.pedidoruta.features.orders.detail

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.text.Html
import android.view.MenuItem
import android.widget.Toast
import androidx.activity.enableEdgeToEdge
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import com.tecopeco.pedidoruta.data.db.DbProvider
import com.tecopeco.pedidoruta.databinding.ActivityOrderDetailBinding
import com.tecopeco.pedidoruta.ui.applyEdgeToEdgePadding
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class OrderDetailActivity : AppCompatActivity() {

    private lateinit var binding: ActivityOrderDetailBinding
    private lateinit var orderNo: String

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()

        binding = ActivityOrderDetailBinding.inflate(layoutInflater)
        setContentView(binding.root)
        binding.root.applyEdgeToEdgePadding()

        // Toolbar estándar
        setSupportActionBar(binding.toolbar)
        supportActionBar?.setDisplayHomeAsUpEnabled(true)
        supportActionBar?.setDisplayShowHomeEnabled(true)

        orderNo = intent.getStringExtra(EXTRA_ORDER_NO) ?: run {
            Toast.makeText(this, "Pedido no válido", Toast.LENGTH_LONG).show()
            finish()
            return
        }

        supportActionBar?.title = "Pedido $orderNo"
        binding.txtTitle.text = "Pedido $orderNo"

        binding.btnReSendWhatsapp.setOnClickListener {
            lifecycleScope.launch {
                val msg = loadMsgWhatsapp() ?: return@launch
                val started = openWhatsAppPicker(msg)
                if (!started) return@launch
                Toast.makeText(this@OrderDetailActivity, "WhatsApp abierto", Toast.LENGTH_SHORT).show()
            }
        }

        binding.btnCopy.setOnClickListener {
            lifecycleScope.launch {
                val msg = loadMsgWhatsapp() ?: return@launch
                val cm = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                cm.setPrimaryClip(ClipData.newPlainText("pedido", msg))
                Toast.makeText(this@OrderDetailActivity, "Copiado", Toast.LENGTH_SHORT).show()
            }
        }

        lifecycleScope.launch { render() }
    }

    override fun onOptionsItemSelected(item: MenuItem): Boolean {
        return when (item.itemId) {
            android.R.id.home -> {
                onBackPressedDispatcher.onBackPressed()
                true
            }
            else -> super.onOptionsItemSelected(item)
        }
    }

    private suspend fun render() {
        val dao = DbProvider.get(applicationContext).ordersDao()
        val o = withContext(Dispatchers.IO) { dao.getOrder(orderNo) }

        if (o == null) {
            Toast.makeText(this, "No se encontró el pedido", Toast.LENGTH_LONG).show()
            finish()
            return
        }

        // Estado
        binding.txtStatus.text = "Estado: ${o.status.name}"

        // Vista del texto (msgPlain si existe, sino msgWhatsapp)
        val text = (o.msgPlain.takeIf { it.isNotBlank() } ?: o.msgWhatsapp).trim()
        if (text.isBlank()) {
            binding.txtBody.text = "Sin contenido"
            return
        }

        try {
            binding.txtBody.text = Html.fromHtml(text.replace("\n", "<br>"), Html.FROM_HTML_MODE_LEGACY)
        } catch (_: Exception) {
            binding.txtBody.text = text
        }
    }

    private suspend fun loadMsgWhatsapp(): String? {
        val dao = DbProvider.get(applicationContext).ordersDao()
        val o = withContext(Dispatchers.IO) { dao.getOrder(orderNo) }

        val msg = o?.msgWhatsapp?.trim().orEmpty()
        if (msg.isBlank()) {
            Toast.makeText(this, "Este pedido no tiene mensaje guardado", Toast.LENGTH_LONG).show()
            return null
        }
        return msg
    }

    private fun openWhatsAppPicker(msg: String): Boolean {
        return try {
            val send = Intent(Intent.ACTION_SEND).apply {
                type = "text/plain"
                putExtra(Intent.EXTRA_TEXT, msg)
                setPackage("com.whatsapp")
            }

            if (send.resolveActivity(packageManager) != null) {
                startActivity(send)
                true
            } else {
                val chooser = Intent.createChooser(
                    Intent(Intent.ACTION_SEND).apply {
                        type = "text/plain"
                        putExtra(Intent.EXTRA_TEXT, msg)
                    },
                    "Reenviar pedido"
                )
                startActivity(chooser)
                true
            }
        } catch (_: Exception) {
            Toast.makeText(this, "No se pudo abrir WhatsApp", Toast.LENGTH_LONG).show()
            false
        }
    }

    companion object {
        const val EXTRA_ORDER_NO = "extra_order_no"
    }
}