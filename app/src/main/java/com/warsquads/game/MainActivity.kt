package com.warsquads.game

import android.app.Activity
import android.app.AlertDialog
import android.text.InputType
import android.view.inputmethod.EditorInfo
import android.widget.EditText
import android.os.Bundle
import android.view.View
import android.view.WindowManager

class MainActivity : Activity() {
    private lateinit var game: GameView

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        game = GameView(this)
        game.onChatRequested = { showCommandChat() }
        setContentView(game)
    }

    private fun showCommandChat() {
        val input = EditText(this).apply {
            hint = "Введите команду, например /dev"
            inputType = InputType.TYPE_CLASS_TEXT
            setSingleLine(true)
            imeOptions = EditorInfo.IME_ACTION_DONE
        }
        val dialog = AlertDialog.Builder(this)
            .setTitle("ZERO SECTOR // RADIO CHAT")
            .setMessage("Командный канал сектора")
            .setView(input)
            .setPositiveButton("ОТПРАВИТЬ") { _, _ ->
                val result = game.executeCommand(input.text.toString())
                AlertDialog.Builder(this).setTitle("СИСТЕМА").setMessage(result).setPositiveButton("OK", null).show()
            }
            .setNegativeButton("ОТМЕНА", null)
            .create()
        dialog.show()
    }

    @Suppress("DEPRECATION")
    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) {
            window.decorView.systemUiVisibility = View.SYSTEM_UI_FLAG_FULLSCREEN or
                View.SYSTEM_UI_FLAG_HIDE_NAVIGATION or
                View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY or
                View.SYSTEM_UI_FLAG_LAYOUT_STABLE
        }
    }
}
