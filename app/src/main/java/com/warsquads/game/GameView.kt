package com.warsquads.game

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.media.AudioManager
import android.media.ToneGenerator
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.SurfaceHolder
import android.view.SurfaceView
import kotlin.math.*
import kotlin.random.Random

private const val K_INF = 0
private const val K_MG = 1
private const val K_SNIPER = 2
private const val K_ROCKET = 3
private const val K_TANK = 4
private const val TEAM_PLAYER = 0
private const val TEAM_ENEMY = 1

private data class UnitType(
    val name: String, val cost: Int, val hp: Float, val damage: Float,
    val range: Float, val cooldown: Float, val speed: Float,
    val color: Int, val radius: Float, val kind: Int, val buildTime: Float
)

private val TYPES = listOf(
    UnitType("Стрелок", 10, 48f, 7f, 190f, .55f, 78f, Color.rgb(112, 170, 115), 11f, K_INF, 1.2f),
    UnitType("Пулемёт", 25, 72f, 4f, 245f, .14f, 62f, Color.rgb(205, 174, 76), 12f, K_MG, 3f),
    UnitType("Снайпер", 40, 38f, 42f, 430f, 2.0f, 56f, Color.rgb(145, 116, 190), 10f, K_SNIPER, 5f),
    UnitType("Гранатомёт", 50, 62f, 62f, 300f, 2.3f, 54f, Color.rgb(205, 116, 70), 12f, K_ROCKET, 5f),
    UnitType("БТР", 120, 390f, 24f, 330f, .85f, 43f, Color.rgb(95, 125, 91), 23f, K_TANK, 12f)
)

private data class Obstacle(val rect: RectF, val cover: Boolean, val label: String)
private class CapturePoint(val x: Float, val y: Float, val name: String) {
    var owner = -1
    var progress = 0f // -1 player, +1 enemy
}
private class Unit(
    val id: Int, val team: Int, val type: UnitType, var x: Float, var y: Float,
    var squad: Int
) {
    var hp = type.hp
    var cooldown = Random.nextFloat() * .4f
    var selected = false
    var order = 0 // 0 advance, 1 move, 2 hold, 3 attack target
    var orderX = x
    var orderY = y
    var targetId = -1
    var anim = Random.nextFloat() * 6f
    var cover = false
}
private data class Shot(val x1: Float, val y1: Float, val x2: Float, val y2: Float, var life: Float, val color: Int)
private data class Explosion(val x: Float, val y: Float, var life: Float, val max: Float, val radius: Float)

class GameView(context: Context) : SurfaceView(context), SurfaceHolder.Callback, Runnable {
    companion object {
        private const val WORLD_W = 2400f
        private const val WORLD_H = 1700f
        private const val HUD_H = 82f
        private const val PANEL_H = 150f
        private const val PLAYING = 0
        private const val WON = 1
        private const val LOST = 2
    }

    private val lock = Any()
    @Volatile private var running = false
    private var thread: Thread? = null
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val tones = ToneGenerator(AudioManager.STREAM_MUSIC, 65)
    var onChatRequested: (() -> kotlin.Unit)? = null
    private var adminOpen = false
    private var godMode = false
    private var showFps = false
    private var fpsValue = 0
    private var fpsFrames = 0
    private var fpsClock = 0L
    private var lastSoundAt = 0L
    private val path = Path()
    private var scale = 1f
    private var viewW = 1280f
    private var viewH = 720f
    private var camX = 0f
    private var camY = 0f
    private var level = 1
    private var state = PLAYING
    private var endTimer = 0f
    private var supply = 80f
    private var enemySupply = 45f
    private var enemyTimer = 2f
    private var playerBaseHp = 1800f
    private var enemyBaseHp = 1500f
    private var baseMax = 1800f
    private var holdBase = false
    private var selectedCount = 0
    private var nextId = 1
    private var nextSquad = 1
    private val buildCooldown = FloatArray(TYPES.size)
    private val units = ArrayList<Unit>()
    private val shots = ArrayList<Shot>()
    private val explosions = ArrayList<Explosion>()
    private val obstacles = ArrayList<Obstacle>()
    private val points = ArrayList<CapturePoint>()

    private var downX = 0f
    private var downY = 0f
    private var lastX = 0f
    private var lastY = 0f
    private var dragging = false
    private var selecting = false
    private var dragRect = RectF()
    private var commandMode = 0 // 0 move, 1 attack-move, 2 hold
    private var uiButton = -1

    init {
        holder.addCallback(this)
        isFocusable = true
        newGame(1)
    }

    override fun surfaceCreated(holder: SurfaceHolder) {
        running = true
        thread = Thread(this, "ZeroSectorGame").also { it.start() }
    }
    override fun surfaceChanged(holder: SurfaceHolder, format: Int, width: Int, height: Int) {
        synchronized(lock) {
            scale = height / 720f
            viewW = width / scale
            viewH = height / scale
            clampCamera()
        }
    }
    override fun surfaceDestroyed(holder: SurfaceHolder) {
        running = false
        try { thread?.join() } catch (_: InterruptedException) { }
        thread = null
    }

    override fun run() {
        var last = System.nanoTime()
        while (running) {
            val now = System.nanoTime()
            val dt = min(.05f, (now - last) / 1_000_000_000f)
            last = now
            synchronized(lock) { update(dt) }
            val canvas = holder.lockCanvas()
            if (canvas != null) {
                try { synchronized(lock) { drawFrame(canvas) } }
                finally { holder.unlockCanvasAndPost(canvas) }
            }
            val spent = (System.nanoTime() - now) / 1_000_000
            if (spent < 16) try { Thread.sleep(16 - spent) } catch (_: InterruptedException) { }
        }
    }

    private fun newGame(lv: Int) {
        level = lv; state = PLAYING; endTimer = 0f
        supply = 80f; enemySupply = 45f; enemyTimer = 2f
        baseMax = 1800f; playerBaseHp = baseMax; enemyBaseHp = 1400f + lv * 180f
        holdBase = false; nextId = 1; nextSquad = 1
        buildCooldown.fill(0f); units.clear(); shots.clear(); explosions.clear()
        points.clear()
        points.add(CapturePoint(760f, 520f, "РЕТРАНСЛЯТОР"))
        points.add(CapturePoint(1200f, 1080f, "ЭНЕРГОУЗЕЛ"))
        points.add(CapturePoint(1640f, 520f, "НИИ-4"))
        obstacles.clear()
        // Static industrial cover: buildings, walls and wrecks.
        obstacles.add(Obstacle(RectF(360f, 280f, 560f, 470f), true, "ЦЕХ"))
        obstacles.add(Obstacle(RectF(600f, 850f, 820f, 1030f), true, "АНГАР"))
        obstacles.add(Obstacle(RectF(970f, 250f, 1130f, 410f), true, "КПП"))
        obstacles.add(Obstacle(RectF(1330f, 850f, 1540f, 1040f), true, "СКЛАД"))
        obstacles.add(Obstacle(RectF(1810f, 270f, 2020f, 470f), true, "ЛАБОРАТОРИЯ"))
        obstacles.add(Obstacle(RectF(1030f, 720f, 1370f, 770f), false, "СТЕНА"))
        obstacles.add(Obstacle(RectF(430f, 1220f, 720f, 1270f), false, "БЕТОННЫЙ БАРЬЕР"))
        spawn(TEAM_PLAYER, TYPES[0], 300f, 790f)
        spawn(TEAM_PLAYER, TYPES[0], 340f, 830f)
        spawn(TEAM_PLAYER, TYPES[0], 340f, 750f)
        spawn(TEAM_PLAYER, TYPES[1], 300f, 870f)
        spawn(TEAM_ENEMY, TYPES[0], 2100f, 790f)
        spawn(TEAM_ENEMY, TYPES[0], 2060f, 830f)
        spawn(TEAM_ENEMY, TYPES[1], 2100f, 870f)
        camX = 0f; camY = 250f
        selectedCount = 0
    }

    private fun spawn(team: Int, type: UnitType, x: Float, y: Float) {
        val squad = nextSquad++
        val u = Unit(nextId++, team, type, x, y, squad)
        u.order = 1
        u.orderX = if (team == TEAM_PLAYER) 1850f else 550f
        u.orderY = y
        units.add(u)
    }

    private fun tryRecruit(index: Int) {
        val type = TYPES[index]
        if (supply < type.cost || buildCooldown[index] > 0f || state != PLAYING) return
        supply -= type.cost
        buildCooldown[index] = type.buildTime
        val alive = units.count { it.team == TEAM_PLAYER }
        val col = alive % 4
        val row = alive / 4
        spawn(TEAM_PLAYER, type, 250f + col * 34f, 760f + row * 38f)
    }

    private fun clampCamera() {
        camX = camX.coerceIn(0f, max(0f, WORLD_W - viewW))
        camY = camY.coerceIn(0f, max(0f, WORLD_H - (viewH - PANEL_H)))
    }
    private fun owned(team: Int) = points.count { it.owner == team }
    private fun distance(ax: Float, ay: Float, bx: Float, by: Float) = hypot(ax - bx, ay - by)

    private fun update(dt: Float) {
        updateEffects(dt)
        fpsFrames++
        val nowMs = System.currentTimeMillis()
        if (nowMs - fpsClock >= 1000L) { fpsValue = fpsFrames; fpsFrames = 0; fpsClock = nowMs }
        if (state != PLAYING) { endTimer += dt; return }
        supply = min(9999f, supply + (4f + owned(TEAM_PLAYER) * 3f) * dt)
        enemySupply += (3.5f + level * .9f + owned(TEAM_ENEMY) * 2.5f) * dt
        for (i in buildCooldown.indices) buildCooldown[i] = max(0f, buildCooldown[i] - dt)
        enemyTimer -= dt
        if (enemyTimer <= 0f) {
            val idx = Random.nextInt(0, min(5, 2 + level))
            val type = TYPES[idx]
            if (enemySupply >= type.cost) {
                enemySupply -= type.cost
                val alive = units.count { it.team == TEAM_ENEMY }
                spawn(TEAM_ENEMY, type, 2150f - (alive % 4) * 30f, 760f + (alive / 4) * 35f)
                enemyTimer = Random.nextFloat() * 1.8f + .9f
            } else enemyTimer = .7f
        }
        updateCapture(dt)
        updateUnits(dt)
        val iterator = units.iterator()
        while (iterator.hasNext()) {
            val u = iterator.next()
            if (u.hp <= 0f) {
                explosions.add(Explosion(u.x, u.y, .35f, .35f, if (u.type.kind == K_TANK) 35f else 18f))
                if (u.team == TEAM_ENEMY) supply += u.type.cost * .25f else enemySupply += u.type.cost * .25f
                iterator.remove()
            }
        }
        if (enemyBaseHp <= 0f) { enemyBaseHp = 0f; state = WON; endTimer = 0f }
        else if (playerBaseHp <= 0f) { playerBaseHp = 0f; state = LOST; endTimer = 0f }
    }

    private fun updateCapture(dt: Float) {
        for (point in points) {
            var pCount = 0; var eCount = 0
            for (u in units) if (distance(u.x, u.y, point.x, point.y) < 115f) {
                if (u.team == TEAM_PLAYER) pCount++ else eCount++
            }
            if (pCount != eCount) {
                val delta = ((eCount - pCount).coerceIn(-4, 4)) * .13f * dt
                point.progress = (point.progress + delta).coerceIn(-1f, 1f)
            }
            if (point.progress <= -1f) point.owner = TEAM_PLAYER
            else if (point.progress >= 1f) point.owner = TEAM_ENEMY
            else if (abs(point.progress) < .5f) point.owner = -1
        }
    }

    private fun updateUnits(dt: Float) {
        for (u in units) {
            if (u.hp <= 0f) continue
            u.cooldown -= dt
            u.cover = obstacles.any { it.cover && it.rect.contains(u.x, u.y) }
            var target: Unit? = null
            var best = u.type.range
            // Explicit attack order first, then nearest visible hostile.
            if (u.targetId >= 0) target = units.firstOrNull { it.id == u.targetId && it.team != u.team && it.hp > 0f }
            if (target == null) {
                for (other in units) if (other.team != u.team && other.hp > 0f) {
                    val d = distance(u.x, u.y, other.x, other.y)
                    if (d < best && !lineBlocked(u.x, u.y, other.x, other.y)) { best = d; target = other }
                }
            } else best = distance(u.x, u.y, target!!.x, target!!.y)

            val enemyBaseX = if (u.team == TEAM_PLAYER) WORLD_W - 110f else 110f
            val baseY = WORLD_H * .5f
            val canShootBase = target == null && distance(u.x, u.y, enemyBaseX, baseY) < u.type.range + 80f
            if (target != null && best <= u.type.range && !lineBlocked(u.x, u.y, target!!.x, target!!.y)) {
                if (u.cooldown <= 0f) shoot(u, target!!)
            } else if (canShootBase) {
                if (u.cooldown <= 0f) {
                    u.cooldown = u.type.cooldown
                    if (u.team == TEAM_PLAYER) enemyBaseHp -= u.type.damage else if (!godMode) playerBaseHp -= u.type.damage
                    shots.add(Shot(u.x, u.y, enemyBaseX, baseY, .11f, Color.rgb(255, 190, 100)))
                }
            } else {
                val goal = if (u.team == TEAM_ENEMY) nearestPoint(u.x, u.y, TEAM_PLAYER) else Pair(u.orderX, u.orderY)
                if (u.order == 3 && target != null) { /* engage */ }
                else moveUnit(u, goal.first, goal.second, dt)
            }
        }
    }

    private fun nearestPoint(x: Float, y: Float, enemyTeam: Int): Pair<Float, Float> {
        val target = points.filter { it.owner != (1 - enemyTeam) }.minByOrNull { distance(x, y, it.x, it.y) }
        return if (target != null) Pair(target.x, target.y) else Pair(if (enemyTeam == TEAM_ENEMY) WORLD_W - 180f else 180f, WORLD_H / 2f)
    }

    private fun shoot(shooter: Unit, target: Unit) {
        playShotSound(shooter.type.kind)
        shooter.cooldown = shooter.type.cooldown
        val coverFactor = if (target.cover) .58f else 1f
        val armorFactor = when {
            shooter.type.kind == K_ROCKET && target.type.kind == K_TANK -> 2.2f
            target.type.kind == K_TANK && shooter.type.kind != K_ROCKET -> .42f
            else -> 1f
        }
        target.hp -= shooter.type.damage * coverFactor * armorFactor
        shots.add(Shot(shooter.x, shooter.y, target.x, target.y, .10f,
            if (shooter.type.kind == K_ROCKET || shooter.type.kind == K_TANK) Color.rgb(255, 125, 65) else Color.rgb(255, 225, 135)))
        if (shooter.type.kind == K_ROCKET || shooter.type.kind == K_TANK) explosions.add(Explosion(target.x, target.y, .2f, .2f, 24f))
    }

    private fun moveUnit(u: Unit, gx: Float, gy: Float, dt: Float) {
        var dx = gx - u.x; var dy = gy - u.y
        val len = hypot(dx, dy)
        if (len < 16f) return
        dx /= len; dy /= len
        // Separation keeps soldiers from stacking into one pixel.
        var sx = 0f; var sy = 0f
        for (other in units) if (other !== u && other.team == u.team) {
            val d = distance(u.x, u.y, other.x, other.y)
            if (d in 0.1f..34f) { sx += (u.x - other.x) / d * (34f - d) / 34f; sy += (u.y - other.y) / d * (34f - d) / 34f }
        }
        var vx = dx + sx * .9f; var vy = dy + sy * .9f
        val vl = hypot(vx, vy).coerceAtLeast(.001f); vx /= vl; vy /= vl
        val nx = u.x + vx * u.type.speed * dt
        val ny = u.y + vy * u.type.speed * dt
        val blocked = obstacles.firstOrNull { expandedContains(it.rect, nx, ny, u.type.radius + 9f) }
        if (blocked != null) {
            // Simple local obstacle steering: try either side of the obstacle.
            val candidates = listOf(Pair(u.x, u.y + u.type.speed * dt), Pair(u.x, u.y - u.type.speed * dt), Pair(u.x + u.type.speed * dt, u.y), Pair(u.x - u.type.speed * dt, u.y))
            val safe = candidates.firstOrNull { !obstacles.any { ob -> expandedContains(ob.rect, it.first, it.second, u.type.radius + 8f) } }
            if (safe != null) { u.x = safe.first; u.y = safe.second }
        } else { u.x = nx; u.y = ny }
        u.x = u.x.coerceIn(55f, WORLD_W - 55f); u.y = u.y.coerceIn(110f, WORLD_H - 90f)
        u.anim += dt
    }

    private fun expandedContains(r: RectF, x: Float, y: Float, pad: Float): Boolean =
        x >= r.left - pad && x <= r.right + pad && y >= r.top - pad && y <= r.bottom + pad

    private fun lineBlocked(x1: Float, y1: Float, x2: Float, y2: Float): Boolean {
        for (ob in obstacles) {
            val steps = 8
            for (i in 1 until steps) {
                val t = i / steps.toFloat()
                if (ob.rect.contains(x1 + (x2 - x1) * t, y1 + (y2 - y1) * t)) return true
            }
        }
        return false
    }

    private fun updateEffects(dt: Float) {
        val si = shots.iterator(); while (si.hasNext()) { val s = si.next(); s.life -= dt; if (s.life <= 0f) si.remove() }
        val ei = explosions.iterator(); while (ei.hasNext()) { val e = ei.next(); e.life -= dt; if (e.life <= 0f) ei.remove() }
    }

    private fun screenToWorld(x: Float, y: Float) = Pair(x + camX, y + camY)
    private fun buttonRect(i: Int): RectF {
        val gap = 7f; val left = 12f; val top = viewH - PANEL_H + 12f
        val width = (viewW - 24f - gap * 6f) / 7f
        return RectF(left + i * (width + gap), top, left + i * (width + gap) + width, viewH - 12f)
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        synchronized(lock) {
            val x = event.x / scale; val y = event.y / scale
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    downX = x; downY = y; lastX = x; lastY = y; dragging = false; selecting = false; uiButton = -1
                    if (state != PLAYING) { if (endTimer > .8f) newGame(if (state == WON) level + 1 else level); return true }
                    if (RectF(viewW - 116f, 8f, viewW - 12f, 70f).contains(x, y)) { uiButton = 99; return true }
                    if (adminOpen) { uiButton = 98; return true }
                    if (y >= viewH - PANEL_H) {
                        val idx = (0..6).firstOrNull { buttonRect(it).contains(x, y) } ?: -1
                        uiButton = idx
                    }
                }
                MotionEvent.ACTION_MOVE -> {
                    if (uiButton >= 0) return true
                    if (y < viewH - PANEL_H && hypot(x - downX, y - downY) > 12f) {
                        if (event.pointerCount >= 2 || downX >= viewW * .72f) {
                            selecting = false
                            dragging = true
                        } else selecting = true
                    }
                    if (dragging) {
                        camX -= x - lastX; camY -= y - lastY; clampCamera()
                    } else if (selecting) {
                        dragRect.set(min(downX, x), min(downY, y), max(downX, x), max(downY, y))
                    }
                    lastX = x; lastY = y
                }
                MotionEvent.ACTION_UP -> {
                    if (uiButton == 99) { onChatRequested?.invoke(); return true }
                    if (uiButton == 98) { handleAdminTap(x, y); return true }
                    if (uiButton >= 0) { handleButton(uiButton); return true }
                    if (state == PLAYING && y < viewH - PANEL_H) {
                        if (selecting) {
                            val a = screenToWorld(dragRect.left, dragRect.top); val b = screenToWorld(dragRect.right, dragRect.bottom)
                            for (u in units) u.selected = u.team == TEAM_PLAYER && u.x in a.first..b.first && u.y in a.second..b.second
                            updateSelectedCount()
                        } else if (!dragging && hypot(x - downX, y - downY) < 18f) {
                            val w = screenToWorld(x, y)
                            val tapped = units.filter { distance(it.x, it.y, w.first, w.second) < it.type.radius + 18f }.minByOrNull { distance(it.x, it.y, w.first, w.second) }
                            if (tapped != null && tapped.team == TEAM_PLAYER) {
                                if ((event.metaState and KeyEvent.META_SHIFT_ON) == 0) units.forEach { it.selected = false }
                                tapped.selected = true; updateSelectedCount()
                            } else if (selectedCount > 0) issueOrder(w.first, w.second, tapped)
                        }
                    }
                    selecting = false; dragging = false
                }
            }
        }
        return true
    }


    private fun playShotSound(kind: Int) {
        val now = System.currentTimeMillis()
        if (now - lastSoundAt < 45L) return
        lastSoundAt = now
        val tone = when (kind) {
            K_SNIPER -> ToneGenerator.TONE_PROP_BEEP2
            K_ROCKET, K_TANK -> ToneGenerator.TONE_PROP_NACK
            K_MG -> ToneGenerator.TONE_PROP_BEEP
            else -> ToneGenerator.TONE_PROP_ACK
        }
        tones.startTone(tone, if (kind == K_MG) 45 else 85)
    }

    fun executeCommand(raw: String): String {
        synchronized(lock) {
        val parts = raw.trim().split(Regex("\\s+"))
        val cmd = parts.firstOrNull()?.lowercase() ?: return "ПУСТАЯ КОМАНДА"
        fun amount(default: Int) = parts.getOrNull(1)?.toIntOrNull()?.coerceIn(1, 9999) ?: default
        return when (cmd) {
            "/dev" -> { adminOpen = true; "ADMIN ACCESS GRANTED" }
            "/give" -> { supply = (supply + amount(500)).coerceAtMost(9999f).toFloat(); "СНАБЖЕНИЕ: ${supply.toInt()}" }
            "/spawn" -> { repeat(amount(1).coerceAtMost(30)) { spawn(TEAM_PLAYER, TYPES[0], 260f + Random.nextInt(0, 100), 760f + Random.nextInt(0, 100)) }; "ОТРЯД СОЗДАН" }
            "/enemy" -> { repeat(amount(1).coerceAtMost(30)) { spawn(TEAM_ENEMY, TYPES[0], 2100f + Random.nextInt(-60, 60), 760f + Random.nextInt(-60, 60)) }; "ПРОТИВНИКИ СОЗДАНЫ" }
            "/heal" -> { units.filter { it.team == TEAM_PLAYER }.forEach { it.hp = it.type.hp }; "ЛИЧНЫЙ СОСТАВ ВОССТАНОВЛЕН" }
            "/capture" -> { points.forEach { it.owner = TEAM_PLAYER; it.progress = -1f }; "СЕКТОР ПОД КОНТРОЛЕМ" }
            "/god" -> { godMode = !godMode; "GOD MODE: ${if (godMode) "ON" else "OFF"}" }
            "/fps" -> { showFps = !showFps; "FPS DISPLAY: ${if (showFps) "ON" else "OFF"}" }
            "/help" -> "/dev /give [n] /spawn [n] /enemy [n] /heal /capture /god /fps"
            else -> "НЕИЗВЕСТНАЯ КОМАНДА. ВВЕДИ /help"
        }
        }
    }

    private fun handleAdminTap(x: Float, y: Float) {
        val cx = viewW / 2f
        val top = (viewH - 490f) / 2f
        val row = ((y - top - 82f) / 54f).toInt()
        when (row) {
            0 -> executeCommand("/give 500")
            1 -> executeCommand("/spawn 5")
            2 -> executeCommand("/heal")
            3 -> executeCommand("/capture")
            4 -> executeCommand("/god")
            5 -> executeCommand("/fps")
            else -> adminOpen = false
        }
    }

    private fun updateSelectedCount() { selectedCount = units.count { it.selected } }
    private fun issueOrder(x: Float, y: Float, target: Unit?) {
        val chosen = units.filter { it.selected }
        if (chosen.isEmpty()) return
        val cols = ceil(sqrt(chosen.size.toFloat())).toInt().coerceAtLeast(1)
        chosen.forEachIndexed { index, u ->
            u.order = commandMode
            u.targetId = if (target != null && target.team != u.team) target.id else -1
            u.orderX = x + (index % cols - cols / 2f) * 30f
            u.orderY = y + (index / cols) * 30f
        }
    }

    private fun handleButton(i: Int) {
        when {
            i < 5 -> tryRecruit(i)
            i == 5 -> commandMode = (commandMode + 1) % 3
            i == 6 -> { holdBase = !holdBase; for (u in units.filter { it.team == TEAM_PLAYER }) { u.order = if (holdBase) 2 else 0; u.orderX = if (holdBase) 360f else 1900f; u.orderY = 850f } }
        }
    }

    private fun teamColor(team: Int) = if (team == TEAM_PLAYER) Color.rgb(65, 190, 175) else Color.rgb(220,  seventy(),  seventy())
    private fun seventy() = 75
    private fun text(c: Canvas, value: String, x: Float, y: Float, size: Float, color: Int, align: Paint.Align = Paint.Align.LEFT) {
        paint.style = Paint.Style.FILL; paint.color = color; paint.textSize = size; paint.textAlign = align
        c.drawText(value, x, y, paint); paint.textAlign = Paint.Align.LEFT
    }
    private fun drawFrame(c: Canvas) {
        c.drawColor(Color.rgb(10, 13, 17)); c.save(); c.scale(scale, scale)
        // World viewport
        c.save(); c.clipRect(0f, HUD_H, viewW, viewH - PANEL_H); c.translate(-camX, -camY)
        drawWorld(c)
        c.restore()
        drawTopHud(c); drawBottomHud(c)
        if (adminOpen) drawAdmin(c)
        if (selecting) { paint.color = Color.argb(55, 80, 220, 205); paint.style = Paint.Style.FILL; c.drawRect(dragRect, paint); paint.color = Color.rgb(90, 240, 220); paint.style = Paint.Style.STROKE; paint.strokeWidth = 2f; c.drawRect(dragRect, paint); paint.style = Paint.Style.FILL }
        if (state != PLAYING) drawEnd(c)
        c.restore()
    }

    private fun drawWorld(c: Canvas) {
        c.drawColor(Color.rgb(39, 43, 42))
        // tiled concrete and asphalt
        paint.color = Color.rgb(49, 53, 51); paint.strokeWidth = 1f
        var x = 0f; while (x <= WORLD_W) { c.drawLine(x, 0f, x, WORLD_H, paint); x += 100f }
        var y = 0f; while (y <= WORLD_H) { c.drawLine(0f, y, WORLD_W, y, paint); y += 100f }
        paint.color = Color.rgb(62, 61, 54); c.drawRect(0f, 760f, WORLD_W, 930f, paint)
        paint.color = Color.rgb(115, 91, 48); paint.strokeWidth = 3f
        for (i in 0..23) c.drawLine(i * 100f, 845f, i * 100f + 45f, 845f, paint)
        // outer fences
        paint.color = Color.rgb(91, 95, 87); paint.style = Paint.Style.STROKE; paint.strokeWidth = 8f
        c.drawRect(25f, 125f, WORLD_W - 25f, WORLD_H - 25f, paint); paint.style = Paint.Style.FILL
        for (ob in obstacles) {
            paint.color = if (ob.cover) Color.rgb(73, 78, 76) else Color.rgb(116, 105, 78)
            c.drawRoundRect(ob.rect, 8f, 8f, paint)
            paint.color = Color.rgb(36, 39, 39); paint.style = Paint.Style.STROKE; paint.strokeWidth = 5f; c.drawRoundRect(ob.rect, 8f, 8f, paint); paint.style = Paint.Style.FILL
            paint.color = Color.rgb(180, 62, 48); c.drawRect(ob.rect.left + 12f, ob.rect.top + 10f, ob.rect.right - 12f, ob.rect.top + 16f, paint)
            text(c, ob.label, ob.rect.centerX(), ob.rect.centerY(), 17f, Color.rgb(190, 190, 175), Paint.Align.CENTER)
        }
        drawBase(c, 105f, WORLD_H / 2f, TEAM_PLAYER)
        drawBase(c, WORLD_W - 105f, WORLD_H / 2f, TEAM_ENEMY)
        for (pt in points) drawPoint(c, pt)
        for (u in units) drawUnit(c, u)
        for (s in shots) { paint.color = s.color; paint.strokeWidth = 3f; c.drawLine(s.x1, s.y1, s.x2, s.y2, paint) }
        for (e in explosions) { val k = e.life / e.max; paint.color = Color.argb((190 * k).toInt(), 255, 125, 50); c.drawCircle(e.x, e.y, e.radius * (1.3f - .3f * k), paint) }
    }

    private fun drawBase(c: Canvas, x: Float, y: Float, team: Int) {
        paint.color = Color.rgb(27, 30, 31); c.drawRoundRect(x - 80f, y - 100f, x + 80f, y + 100f, 10f, 10f, paint)
        paint.color = teamColor(team); c.drawRect(x - 78f, y - 94f, x + 78f, y - 82f, paint)
        paint.color = Color.rgb(95, 96, 88); c.drawRect(x - 42f, y - 55f, x + 42f, y + 55f, paint)
        paint.color = Color.rgb(38, 42, 42); c.drawRect(x - 22f, y - 35f, x + 22f, y + 35f, paint)
        paint.color = Color.rgb(210, 65, 48); c.drawCircle(x, y - 72f, 7f + sin(System.nanoTime() / 180_000_000.0).toFloat().absoluteValue * 3f, paint)
        text(c, if (team == 0) "БАЗА СЕВЕР" else "УЗЕЛ ПРОТИВНИКА", x, y + 130f, 18f, Color.WHITE, Paint.Align.CENTER)
    }

    private fun drawPoint(c: Canvas, pt: CapturePoint) {
        paint.color = Color.argb(45, 0, 0, 0); c.drawCircle(pt.x, pt.y, 100f, paint)
        paint.color = when (pt.owner) { TEAM_PLAYER -> teamColor(0); TEAM_ENEMY -> teamColor(1); else -> Color.LTGRAY }
        paint.strokeWidth = 6f; paint.style = Paint.Style.STROKE; c.drawCircle(pt.x, pt.y, 42f, paint); paint.style = Paint.Style.FILL
        paint.color = Color.rgb(24, 28, 29); c.drawCircle(pt.x, pt.y, 27f, paint)
        paint.color = when { pt.progress < 0f -> teamColor(0); pt.progress > 0f -> teamColor(1); else -> Color.GRAY }
        c.drawArc(pt.x - 35f, pt.y - 35f, pt.x + 35f, pt.y + 35f, -90f, pt.progress * 360f, false, paint)
        text(c, "${points.indexOf(pt) + 1}", pt.x, pt.y + 9f, 25f, Color.WHITE, Paint.Align.CENTER)
        text(c, pt.name, pt.x, pt.y + 72f, 17f, Color.rgb(225, 220, 190), Paint.Align.CENTER)
    }

    private fun drawUnit(c: Canvas, u: Unit) {
        val col = teamColor(u.team); val r = u.type.radius
        paint.color = Color.argb(80, 0, 0, 0); c.drawOval(u.x - r, u.y + r * .55f, u.x + r, u.y + r * 1.1f, paint)
        if (u.type.kind == K_TANK) {
            paint.color = Color.rgb(39, 48, 42); c.drawRoundRect(u.x - 25f, u.y - 18f, u.x + 25f, u.y + 18f, 7f, 7f, paint)
            paint.color = col; c.drawRoundRect(u.x - 17f, u.y - 13f, u.x + 17f, u.y + 13f, 5f, 5f, paint)
            paint.color = Color.rgb(25, 29, 28); c.drawRect(u.x - 4f, u.y - 5f, u.x + 30f, u.y + 5f, paint)
        } else {
            paint.color = Color.rgb(28, 32, 32); c.drawCircle(u.x, u.y, r + 3f, paint)
            paint.color = col; c.drawCircle(u.x, u.y, r, paint)
            paint.color = u.type.color; c.drawCircle(u.x, u.y - 2f, r * .48f, paint)
            paint.color = Color.rgb(25, 29, 30); paint.strokeWidth = 3f
            c.drawLine(u.x, u.y, u.x + 17f, u.y + 2f, paint)
        }
        if (u.selected) {
            paint.color = Color.rgb(100, 245, 220); paint.style = Paint.Style.STROKE; paint.strokeWidth = 2.5f
            c.drawCircle(u.x, u.y, r + 9f, paint); paint.style = Paint.Style.FILL
        }
        if (u.hp < u.type.hp) {
            paint.color = Color.DKGRAY; c.drawRect(u.x - 18f, u.y - r - 12f, u.x + 18f, u.y - r - 7f, paint)
            paint.color = Color.rgb(105, 220, 110); c.drawRect(u.x - 18f, u.y - r - 12f, u.x - 18f + 36f * (u.hp / u.type.hp).coerceIn(0f, 1f), u.y - r - 7f, paint)
        }
    }

    private fun drawTopHud(c: Canvas) {
        paint.color = Color.argb(235, 13, 17, 20); c.drawRect(0f, 0f, viewW, HUD_H, paint)
        text(c, "AMELIA: ZERO SECTOR", 18f, 30f, 23f, Color.rgb(220, 70, 55))
        text(c, "СЕКТОР ${level.toString().padStart(2, '0')}", viewW / 2f, 29f, 22f, Color.WHITE, Paint.Align.CENTER)
        text(c, "СНАБЖЕНИЕ: ${supply.toInt()}  (+${(4 + owned(0) * 3)}/с)", 18f, 62f, 19f, Color.rgb(235, 205, 120))
        drawBar(c, 18f, 69f, 210f, 77f, playerBaseHp / baseMax, teamColor(0), false)
        drawBar(c, viewW - 210f, 69f, viewW - 18f, 77f, enemyBaseHp / (1400f + level * 180f), teamColor(1), true)
        text(c, "НАША БАЗА", 220f, 62f, 15f, Color.LTGRAY)
        text(c, "ВРАЖЕСКИЙ УЗЕЛ", viewW - 220f, 62f, 15f, Color.LTGRAY, Paint.Align.RIGHT)
        paint.color = Color.rgb(45, 78, 66)
        c.drawRoundRect(RectF(viewW - 116f, 8f, viewW - 12f, 65f), 7f, 7f, paint)
        text(c, "ЧАТ / DEV", viewW - 64f, 42f, 17f, Color.rgb(135, 255, 180), Paint.Align.CENTER)
        if (showFps) text(c, "FPS $fpsValue", viewW - 130f, 86f, 14f, Color.YELLOW, Paint.Align.RIGHT)
    }

    private fun drawBar(c: Canvas, l: Float, t: Float, r: Float, b: Float, k: Float, color: Int, reverse: Boolean) {
        paint.color = Color.DKGRAY; c.drawRect(l, t, r, b, paint); paint.color = color
        val w = (r - l) * k.coerceIn(0f, 1f)
        if (reverse) c.drawRect(r - w, t, r, b, paint) else c.drawRect(l, t, l + w, b, paint)
    }

    private fun drawBottomHud(c: Canvas) {
        val top = viewH - PANEL_H
        paint.color = Color.argb(245, 13, 17, 20); c.drawRect(0f, top, viewW, viewH, paint)
        text(c, "НАБОР ЛИЧНОГО СОСТАВА", 16f, top + 25f, 17f, Color.rgb(190, 195, 185))
        for (i in 0..6) {
            val r = buttonRect(i)
            paint.color = when { i < 5 -> TYPES[i].color; i == 5 -> Color.rgb(75, 100, 105); else -> Color.rgb(110, 75, 48) }
            c.drawRoundRect(r, 7f, 7f, paint)
            if (i < 5) {
                val t = TYPES[i]
                text(c, t.name, r.centerX(), r.top + 34f, 17f, Color.WHITE, Paint.Align.CENTER)
                text(c, "${t.cost}", r.centerX(), r.bottom - 15f, 20f, Color.rgb(255, 225, 140), Paint.Align.CENTER)
                if (buildCooldown[i] > 0f) {
                    paint.color = Color.argb(150, 0, 0, 0); c.drawRect(r.left, r.top, r.right, r.top + r.height() * buildCooldown[i] / t.buildTime, paint)
                }
            } else if (i == 5) {
                text(c, when (commandMode) { 0 -> "ПРИКАЗ"; 1 -> "АТАКА"; else -> "ДЕРЖАТЬ" }, r.centerX(), r.centerY() + 7f, 18f, Color.WHITE, Paint.Align.CENTER)
            } else {
                text(c, if (holdBase) "СБРОС" else "ОБОРОНА", r.centerX(), r.centerY() + 7f, 17f, Color.WHITE, Paint.Align.CENTER)
            }
        }
        text(c, "Выбрано: $selectedCount  •  Тап: выбор/приказ • Рамка: выделение • Два пальца: камера", 16f, top + 47f, 15f, Color.LTGRAY)
    }


    private fun drawAdmin(c: Canvas) {
        val w = min(560f, viewW - 40f)
        val h = 490f
        val l = (viewW - w) / 2f
        val t = (viewH - h) / 2f
        paint.color = Color.argb(238, 7, 17, 15); c.drawRoundRect(l, t, l + w, t + h, 12f, 12f, paint)
        paint.color = Color.rgb(75, 190, 125); paint.style = Paint.Style.STROKE; paint.strokeWidth = 2f
        c.drawRoundRect(l, t, l + w, t + h, 12f, 12f, paint); paint.style = Paint.Style.FILL
        text(c, "НИИ-4 // ADMIN TERMINAL", l + 22f, t + 38f, 23f, Color.rgb(125, 245, 160))
        text(c, "КОМАНДНЫЙ ДОСТУП РАЗРАБОТЧИКА", l + 22f, t + 63f, 13f, Color.LTGRAY)
        val labels = listOf(" +500 СНАБЖЕНИЯ", "СОЗДАТЬ 5 БОЙЦОВ", "ВОССТАНОВИТЬ ОТРЯД", "ЗАХВАТИТЬ ВСЕ ТОЧКИ", "GOD MODE: ${if (godMode) "ON" else "OFF"}", "FPS: ${if (showFps) "ON" else "OFF"}", "ЗАКРЫТЬ МЕНЮ")
        labels.forEachIndexed { i, label ->
            val yy = t + 82f + i * 54f
            paint.color = if (i == 6) Color.rgb(90, 48, 42) else Color.rgb(25, 55, 42)
            c.drawRoundRect(l + 18f, yy, l + w - 18f, yy + 44f, 6f, 6f, paint)
            text(c, label, l + 32f, yy + 29f, 17f, Color.rgb(165, 245, 180))
        }
    }

    private fun drawEnd(c: Canvas) {
        paint.color = Color.argb(205, 0, 0, 0); c.drawRect(0f, 0f, viewW, viewH, paint)
        text(c, if (state == WON) "СЕКТОР ЗАЧИЩЕН" else "БАЗА ПОТЕРЯНА", viewW / 2f, viewH / 2f - 15f, 42f,
            if (state == WON) Color.rgb(110, 235, 180) else Color.rgb(235, 85, 65), Paint.Align.CENTER)
        if (endTimer > .8f) text(c, "КОСНИТЕСЬ ДЛЯ ПРОДОЛЖЕНИЯ", viewW / 2f, viewH / 2f + 35f, 21f, Color.WHITE, Paint.Align.CENTER)
    }
}
