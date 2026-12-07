package com.webtv.app

import android.app.AlertDialog
import android.content.Intent
import android.os.Bundle
import android.view.KeyEvent
import android.view.inputmethod.EditorInfo
import android.widget.ArrayAdapter
import android.widget.Button
import android.widget.CheckBox
import android.widget.EditText
import android.widget.ListView
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity

/** Pantalla de inicio: escribir una URL y ver favoritos / recientes. */
class HomeActivity : AppCompatActivity() {

    private lateinit var store: Store
    private lateinit var urlInput: EditText
    private lateinit var list: ListView
    private var items: List<Entry> = emptyList()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_home)
        store = Store(this)

        urlInput = findViewById(R.id.urlInput)
        list = findViewById(R.id.list)
        list.emptyView = findViewById<TextView>(R.id.emptyText)

        findViewById<Button>(R.id.btnOpen).setOnClickListener { open(urlInput.text.toString()) }

        urlInput.setOnEditorActionListener { _, actionId, event ->
            val enter = event != null && event.keyCode == KeyEvent.KEYCODE_ENTER && event.action == KeyEvent.ACTION_DOWN
            if (actionId == EditorInfo.IME_ACTION_GO || enter) { open(urlInput.text.toString()); true } else false
        }

        list.setOnItemClickListener { _, _, pos, _ -> open(items[pos].url) }
        list.setOnItemLongClickListener { _, _, pos, _ ->
            val url = items[pos].url
            AlertDialog.Builder(this)
                .setMessage("¿Quitar de la lista?\n\n$url")
                .setPositiveButton("Quitar") { _, _ -> store.remove(url); refresh() }
                .setNegativeButton("Cancelar", null)
                .show()
            true
        }

        val auto = findViewById<CheckBox>(R.id.autoOpen)
        auto.isChecked = store.autoOpen
        auto.setOnCheckedChangeListener { _, c -> store.autoOpen = c }

        // Al iniciar la app, abrir directamente la última página (si está activado)
        if (savedInstanceState == null && store.autoOpen) store.lastUrl?.let { open(it) }
    }

    override fun onResume() {
        super.onResume()
        refresh()
    }

    private fun refresh() {
        items = store.entries().sortedByDescending { it.fav }
        val labels = items.map {
            (if (it.fav) "★   " else "🕘   ") + it.url.removePrefix("https://").removePrefix("http://")
        }
        list.adapter = ArrayAdapter(this, R.layout.item_url, labels)
    }

    private fun open(raw: String) {
        val url = normalizeUrl(raw)
        if (url.isEmpty()) {
            Toast.makeText(this, "Escribe una dirección web", Toast.LENGTH_SHORT).show()
            return
        }
        startActivity(Intent(this, BrowserActivity::class.java).putExtra("url", url))
    }
}
