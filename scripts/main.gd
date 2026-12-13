extends Node2D

# AMELIA: ZERO SECTOR — Prototype 0.1
# Touch controls:
# 1) Tap a friendly squad to select it.
# 2) Tap ground to move it.
# 3) Tap an enemy to order an attack.
# 4) Move close to the radio tower to capture it.
# Buttons at the bottom recruit and issue a capture order.

const MAP_SIZE := Vector2(1800, 1200)
const CAPTURE_CENTER := Vector2(1180, 565)
const CAPTURE_RADIUS := 92.0
const FRIENDLY := Color(0.30, 0.82, 0.68)
const ENEMY := Color(0.86, 0.28, 0.22)
const GOLD := Color(0.93, 0.72, 0.30)

var camera: Camera2D
var squads: Array[Dictionary] = []
var enemies: Array[Dictionary] = []
var selected_id := -1
var next_id := 1
var credits := 180
var manpower := 12
var territory_owned := false
var capture_progress := 0.0
var status_text := "СЕКТОР 01: СВЯЗЬ УСТАНОВЛЕНА"
var status_timer := 4.0
var ui_layer: CanvasLayer
var status_label: Label
var resource_label: Label
var selected_label: Label
var capture_button: Button
var recruit_button: Button
var pointer_down := false
var pointer_dragged := false
var pointer_start := Vector2.ZERO
var camera_start := Vector2.ZERO

func _ready() -> void:
    get_viewport().size_changed.connect(_layout_ui)
    camera = Camera2D.new()
    camera.position = Vector2(850, 570)
    camera.zoom = Vector2(1.0, 1.0)
    add_child(camera)
    camera.make_current()

    _spawn_squad(Vector2(650, 540), 4, "ПАТРУЛЬ")
    _spawn_squad(Vector2(700, 680), 3, "ШТУРМ")
    _spawn_enemy(Vector2(1320, 540))
    _spawn_enemy(Vector2(1370, 600))
    _spawn_enemy(Vector2(1430, 550))
    _build_ui()
    _say("ЗОНА ZERO. Найдите радиовышку и установите контроль.")
    queue_redraw()

func _build_ui() -> void:
    ui_layer = CanvasLayer.new()
    add_child(ui_layer)

    var top := PanelContainer.new()
    top.position = Vector2(12, 10)
    top.size = Vector2(936, 48)
    top.add_theme_stylebox_override("panel", _panel_style(Color(0.035, 0.055, 0.052, 0.94), Color(0.35, 0.65, 0.55)))
    ui_layer.add_child(top)

    var top_row := HBoxContainer.new()
    top_row.add_theme_constant_override("separation", 22)
    top.add_child(top_row)

    var title := Label.new()
    title.text = "  AMELIA // ZERO SECTOR"
    title.add_theme_color_override("font_color", Color(0.65, 0.95, 0.82))
    title.add_theme_font_size_override("font_size", 17)
    top_row.add_child(title)

    resource_label = Label.new()
    resource_label.size_flags_horizontal = Control.SIZE_EXPAND_FILL
    resource_label.horizontal_alignment = HORIZONTAL_ALIGNMENT_RIGHT
    resource_label.add_theme_color_override("font_color", Color(0.9, 0.82, 0.62))
    top_row.add_child(resource_label)

    var bottom := PanelContainer.new()
    bottom.anchor_left = 0.0
    bottom.anchor_top = 1.0
    bottom.anchor_right = 1.0
    bottom.anchor_bottom = 1.0
    bottom.offset_left = 12
    bottom.offset_top = -76
    bottom.offset_right = -12
    bottom.offset_bottom = -10
    bottom.add_theme_stylebox_override("panel", _panel_style(Color(0.035, 0.055, 0.052, 0.94), Color(0.35, 0.65, 0.55)))
    ui_layer.add_child(bottom)

    var row := HBoxContainer.new()
    row.add_theme_constant_override("separation", 10)
    bottom.add_child(row)

    selected_label = Label.new()
    selected_label.text = "ОТРЯД: НЕ ВЫБРАН"
    selected_label.size_flags_horizontal = Control.SIZE_EXPAND_FILL
    selected_label.vertical_alignment = VERTICAL_ALIGNMENT_CENTER
    selected_label.add_theme_color_override("font_color", Color(0.8, 0.9, 0.84))
    row.add_child(selected_label)

    capture_button = Button.new()
    capture_button.text = "ЗАХВАТ ВЫШКИ"
    capture_button.custom_minimum_size = Vector2(150, 44)
    capture_button.pressed.connect(_order_capture)
    _style_button(capture_button)
    row.add_child(capture_button)

    recruit_button = Button.new()
    recruit_button.text = "НАНЯТЬ СКВАД · 80"
    recruit_button.custom_minimum_size = Vector2(180, 44)
    recruit_button.pressed.connect(_recruit)
    _style_button(recruit_button)
    row.add_child(recruit_button)

    status_label = Label.new()
    status_label.anchor_left = 0.08
    status_label.anchor_right = 0.92
    status_label.anchor_top = 0.13
    status_label.anchor_bottom = 0.13
    status_label.offset_top = 8
    status_label.offset_bottom = 38
    status_label.horizontal_alignment = HORIZONTAL_ALIGNMENT_CENTER
    status_label.add_theme_color_override("font_color", Color(0.96, 0.82, 0.48))
    status_label.add_theme_font_size_override("font_size", 15)
    ui_layer.add_child(status_label)
    _layout_ui()
    _update_ui()

func _layout_ui() -> void:
    if ui_layer == null:
        return
    var vp := get_viewport_rect().size
    # Keep HUD readable in both the editor and a phone landscape display.
    var top := ui_layer.get_child(0) as PanelContainer
    top.size.x = maxf(320.0, vp.x - 24.0)

func _panel_style(bg: Color, border_color: Color) -> StyleBoxFlat:
    var s := StyleBoxFlat.new()
    s.bg_color = bg
    s.border_color = border_color
    s.set_border_width_all(1)
    s.set_corner_radius_all(5)
    s.content_margin_left = 8
    s.content_margin_right = 8
    s.content_margin_top = 5
    s.content_margin_bottom = 5
    return s

func _style_button(b: Button) -> void:
    b.add_theme_color_override("font_color", Color(0.88, 0.98, 0.91))
    b.add_theme_color_override("font_hover_color", Color.WHITE)
    b.add_theme_stylebox_override("normal", _panel_style(Color(0.12, 0.25, 0.21), Color(0.38, 0.78, 0.62)))
    b.add_theme_stylebox_override("hover", _panel_style(Color(0.18, 0.34, 0.28), Color(0.65, 0.95, 0.75)))
    b.add_theme_stylebox_override("pressed", _panel_style(Color(0.25, 0.42, 0.31), GOLD))

func _spawn_squad(pos: Vector2, count: int, squad_name: String) -> void:
    var members: Array[Dictionary] = []
    for i in count:
        members.append({"hp": 100.0, "cooldown": randf()})
    squads.append({
        "id": next_id,
        "name": squad_name,
        "pos": pos,
        "target": pos,
        "members": members,
        "order": "ОБОРОНА",
        "attack_target": -1,
        "color": FRIENDLY
    })
    next_id += 1

func _spawn_enemy(pos: Vector2) -> void:
    enemies.append({"pos": pos, "hp": 100.0, "cooldown": randf_range(0.2, 1.0), "alive": true})

func _process(delta: float) -> void:
    status_timer = maxf(0.0, status_timer - delta)
    _update_squads(delta)
    _update_enemies(delta)
    _update_capture(delta)
    _update_ui()
    queue_redraw()

func _update_squads(delta: float) -> void:
    for squad in squads:
        var p: Vector2 = squad["pos"]
        var target: Vector2 = squad["target"]
        var attack_id: int = squad["attack_target"]
        if attack_id >= 0 and attack_id < enemies.size() and enemies[attack_id]["alive"]:
            target = enemies[attack_id]["pos"]
            squad["target"] = target
            if p.distance_to(target) < 245.0:
                squad["members"] = _squad_fire(squad["members"], attack_id, delta)
        var speed := 105.0
        if p.distance_to(target) > 5.0:
            p = p.move_toward(target, speed * delta)
        squad["pos"] = p

func _squad_fire(members: Array, enemy_id: int, delta: float) -> Array:
    var living := 0
    for member in members:
        if member["hp"] > 0.0:
            living += 1
            member["cooldown"] -= delta
            if member["cooldown"] <= 0.0:
                member["cooldown"] = 1.05
                enemies[enemy_id]["hp"] -= 9.0
                if enemies[enemy_id]["hp"] <= 0.0:
                    enemies[enemy_id]["alive"] = false
                    _say("ЦЕЛЬ УСТРАНЕНА. СЕКТОР ОЧИЩАЕТСЯ.")
                    break
    return members

func _update_enemies(delta: float) -> void:
    for enemy in enemies:
        if not enemy["alive"]:
            continue
        var nearest: Dictionary = {}
        var best := 260.0
        for squad in squads:
            var d: float = enemy["pos"].distance_to(squad["pos"])
            if d < best:
                best = d
                nearest = squad
        if not nearest.is_empty():
            var ep: Vector2 = enemy["pos"]
            var sp: Vector2 = nearest["pos"]
            if best > 125.0:
                enemy["pos"] = ep.move_toward(sp, 48.0 * delta)
            else:
                enemy["cooldown"] -= delta
                if enemy["cooldown"] <= 0.0:
                    enemy["cooldown"] = 1.35
                    _damage_squad(nearest, 12.0)

func _damage_squad(squad: Dictionary, damage: float) -> void:
    var members: Array = squad["members"]
    for member in members:
        if member["hp"] > 0.0:
            member["hp"] = maxf(0.0, member["hp"] - damage)
            break
    squad["members"] = members
    if _living_count(squad) == 0:
        _say("ОТРЯД " + str(squad["name"]) + " ПОТЕРЯН.")

func _living_count(squad: Dictionary) -> int:
    var n := 0
    for member in squad["members"]:
        if member["hp"] > 0.0:
            n += 1
    return n

func _update_capture(delta: float) -> void:
    var friendly_near := false
    var enemies_near := false
    for squad in squads:
        if _living_count(squad) > 0 and squad["pos"].distance_to(CAPTURE_CENTER) < CAPTURE_RADIUS:
            friendly_near = true
    for enemy in enemies:
        if enemy["alive"] and enemy["pos"].distance_to(CAPTURE_CENTER) < CAPTURE_RADIUS + 35.0:
            enemies_near = true
    if not territory_owned and friendly_near and not enemies_near:
        capture_progress = minf(100.0, capture_progress + delta * 13.0)
        if capture_progress >= 100.0:
            territory_owned = true
            credits += 120
            _say("РАДИОВЫШКА ЗАХВАЧЕНА. +120 КРЕДИТОВ.")
    elif not territory_owned and enemies_near:
        capture_progress = maxf(0.0, capture_progress - delta * 5.0)

func _unhandled_input(event: InputEvent) -> void:
    if event is InputEventScreenTouch:
        if event.pressed:
            if _is_hud_position(event.position):
                return
            pointer_down = true
            pointer_dragged = false
            pointer_start = event.position
            camera_start = camera.position
        else:
            if pointer_down and not pointer_dragged:
                _tap_screen(pointer_start)
            pointer_down = false
            pointer_dragged = false

    elif event is InputEventScreenDrag:
        if pointer_down:
            if pointer_start.distance_to(event.position) > 12.0:
                pointer_dragged = true
            if pointer_dragged:
                camera.position = camera_start - (event.position - pointer_start) / camera.zoom

    elif event is InputEventMouseButton and event.button_index == MOUSE_BUTTON_LEFT:
        if event.pressed:
            if _is_hud_position(event.position):
                return
            pointer_down = true
            pointer_dragged = false
            pointer_start = event.position
            camera_start = camera.position
        else:
            if pointer_down and not pointer_dragged:
                _tap_screen(pointer_start)
            pointer_down = false
            pointer_dragged = false

    elif event is InputEventMouseMotion and pointer_down:
        if pointer_start.distance_to(event.position) > 8.0:
            pointer_dragged = true
        if pointer_dragged:
            camera.position = camera_start - (event.position - pointer_start) / camera.zoom

func _is_hud_position(screen_pos: Vector2) -> bool:
    return screen_pos.y < 62.0 or screen_pos.y > get_viewport_rect().size.y - 88.0

func _tap_screen(screen_pos: Vector2) -> void:
    var world_pos := get_viewport().get_canvas_transform().affine_inverse() * screen_pos
    _handle_world_tap(world_pos)

func _handle_world_tap(pos: Vector2) -> void:
    var nearest_id := -1
    var nearest_dist := 48.0
    for i in squads.size():
        var d: float = squads[i]["pos"].distance_to(pos)
        if d < nearest_dist and _living_count(squads[i]) > 0:
            nearest_dist = d
            nearest_id = i
    if nearest_id >= 0:
        selected_id = nearest_id
        _say("ВЫБРАН ОТРЯД: " + str(squads[selected_id]["name"]))
        return

    var enemy_id := -1
    var enemy_dist := 42.0
    for i in enemies.size():
        if enemies[i]["alive"]:
            var d: float = enemies[i]["pos"].distance_to(pos)
            if d < enemy_dist:
                enemy_dist = d
                enemy_id = i

    if selected_id >= 0 and selected_id < squads.size():
        if enemy_id >= 0:
            squads[selected_id]["attack_target"] = enemy_id
            squads[selected_id]["order"] = "АТАКА"
            _say("ПРИКАЗ: АТАКОВАТЬ ЦЕЛЬ")
        else:
            squads[selected_id]["target"] = _clamp_to_map(pos)
            squads[selected_id]["attack_target"] = -1
            squads[selected_id]["order"] = "ПЕРЕМЕЩЕНИЕ"
            _say("ПРИКАЗ: ПЕРЕМЕЩЕНИЕ")
    else:
        _say("КОСНИТЕСЬ СВОЕГО ОТРЯДА ДЛЯ ВЫБОРА")

func _clamp_to_map(p: Vector2) -> Vector2:
    return Vector2(clampf(p.x, 40.0, MAP_SIZE.x - 40.0), clampf(p.y, 90.0, MAP_SIZE.y - 40.0))

func _order_capture() -> void:
    if selected_id < 0 or selected_id >= squads.size():
        _say("СНАЧАЛА ВЫБЕРИТЕ ОТРЯД")
        return
    squads[selected_id]["target"] = CAPTURE_CENTER
    squads[selected_id]["attack_target"] = -1
    squads[selected_id]["order"] = "ЗАХВАТ"
    _say("ПРИКАЗ: ЗАНЯТЬ РАДИОВЫШКУ")

func _recruit() -> void:
    if credits < 80:
        _say("НЕДОСТАТОЧНО КРЕДИТОВ")
        return
    credits -= 80
    _spawn_squad(Vector2(510, 790), 3, "НОВЫЙ СКВАД")
    selected_id = squads.size() - 1
    _say("НАНЯТ НОВЫЙ ОТРЯД: 3 БОЙЦА")

func _say(message: String) -> void:
    status_text = message
    status_timer = 3.2

func _update_ui() -> void:
    if resource_label == null:
        return
    var owned := "ВЫШКА: НАША" if territory_owned else "ВЫШКА: НЕЙТРАЛЬНАЯ"
    resource_label.text = "КРЕДИТЫ %d   ЛЮДИ %d   %s  " % [credits, manpower, owned]
    if selected_id >= 0 and selected_id < squads.size():
        var s: Dictionary = squads[selected_id]
        selected_label.text = "%s  |  БОЙЦОВ: %d/%d  |  %s" % [s["name"], _living_count(s), s["members"].size(), s["order"]]
    else:
        selected_label.text = "ОТРЯД: НЕ ВЫБРАН  |  КОСНИТЕСЬ БОЙЦА"
    recruit_button.disabled = credits < 80
    capture_button.disabled = selected_id < 0
    if status_timer > 0.0:
        status_label.text = status_text
    elif not territory_owned:
        status_label.text = "РАДИОВЫШКА · ПРОГРЕСС ЗАХВАТА: %d%%" % int(capture_progress)
    else:
        status_label.text = "РАДИОВЫШКА ПОД КОНТРОЛЕМ · РЕСУРСНЫЙ УЗЕЛ АКТИВЕН"

func _draw() -> void:
    _draw_map()
    _draw_capture_point()
    for enemy in enemies:
        if enemy["alive"]:
            _draw_unit(enemy["pos"], ENEMY, "В")
    for i in squads.size():
        var squad: Dictionary = squads[i]
        _draw_squad(squad, i == selected_id)

func _draw_map() -> void:
    draw_rect(Rect2(Vector2.ZERO, MAP_SIZE), Color(0.12, 0.15, 0.12), true)
    # Irregular industrial terrain blocks.
    for x in range(0, 1800, 100):
        for y in range(0, 1200, 100):
            var shade := 0.012 * float(((x * 7 + y * 3) % 5))
            draw_rect(Rect2(x + 2, y + 2, 96, 96), Color(0.15 + shade, 0.17 + shade, 0.14 + shade), false, 1.0)
    # Roads.
    draw_rect(Rect2(0, 455, 1800, 78), Color(0.24, 0.24, 0.20), true)
    draw_rect(Rect2(900, 0, 72, 1200), Color(0.22, 0.23, 0.19), true)
    for x in range(20, 1800, 70):
        draw_line(Vector2(x, 494), Vector2(x + 34, 494), Color(0.58, 0.52, 0.35, 0.45), 2.0)
    # Buildings.
    _building(Vector2(290, 230), Vector2(210, 135), "ЖИЛОЙ БЛОК")
    _building(Vector2(540, 860), Vector2(260, 145), "РЕМБАЗА")
    _building(Vector2(1090, 235), Vector2(260, 150), "НИИ «ОРБИТА»")
    _building(Vector2(1510, 820), Vector2(240, 150), "ВОЕННЫЙ СКЛАД")
    # Fences and debris.
    for i in range(8):
        var x := 1030.0 + i * 27.0
        draw_line(Vector2(x, 405), Vector2(x, 445), Color(0.48, 0.45, 0.34), 3.0)
    for p in [Vector2(390, 650), Vector2(430, 680), Vector2(980, 740), Vector2(1450, 320), Vector2(1580, 360)]:
        draw_circle(p, 15, Color(0.25, 0.24, 0.19))
        draw_circle(p + Vector2(7, -4), 7, Color(0.35, 0.31, 0.22))
    draw_string(ThemeDB.fallback_font, Vector2(80, 105), "СЕВЕРНЫЙ ЖИЛОЙ МАССИВ", HORIZONTAL_ALIGNMENT_LEFT, -1, 15, Color(0.68, 0.72, 0.62, 0.75))
    draw_string(ThemeDB.fallback_font, Vector2(1030, 105), "НАУЧНО-ПРОМЫШЛЕННЫЙ КОМПЛЕКС", HORIZONTAL_ALIGNMENT_LEFT, -1, 15, Color(0.68, 0.72, 0.62, 0.75))

func _building(center: Vector2, size: Vector2, label: String) -> void:
    var r := Rect2(center - size / 2.0, size)
    draw_rect(r, Color(0.20, 0.22, 0.19), true)
    draw_rect(r, Color(0.48, 0.49, 0.39), false, 4.0)
    for x in range(int(r.position.x + 18), int(r.end.x - 10), 38):
        draw_rect(Rect2(x, r.position.y + 18, 18, 13), Color(0.48, 0.27, 0.16), true)
        draw_rect(Rect2(x, r.end.y - 30, 18, 13), Color(0.48, 0.27, 0.16), true)
    draw_string(ThemeDB.fallback_font, Vector2(r.position.x, r.end.y + 22), label, HORIZONTAL_ALIGNMENT_LEFT, -1, 13, Color(0.80, 0.80, 0.69))

func _draw_capture_point() -> void:
    draw_circle(CAPTURE_CENTER, CAPTURE_RADIUS, Color(0.80, 0.68, 0.32, 0.08))
    draw_arc(CAPTURE_CENTER, CAPTURE_RADIUS, 0, TAU, 64, GOLD if territory_owned else Color(0.82, 0.68, 0.34), 3.0)
    draw_rect(Rect2(CAPTURE_CENTER.x - 8, CAPTURE_CENTER.y - 78, 16, 78), Color(0.54, 0.57, 0.49), true)
    draw_line(CAPTURE_CENTER + Vector2(0, -75), CAPTURE_CENTER + Vector2(42, -58), GOLD, 3.0)
    draw_line(CAPTURE_CENTER + Vector2(0, -75), CAPTURE_CENTER + Vector2(-40, -60), GOLD, 3.0)
    draw_string(ThemeDB.fallback_font, CAPTURE_CENTER + Vector2(-62, 32), "РАДИОВЫШКА", HORIZONTAL_ALIGNMENT_LEFT, -1, 14, GOLD)
    if not territory_owned:
        draw_rect(Rect2(CAPTURE_CENTER.x - 48, CAPTURE_CENTER.y + 44, 96, 8), Color(0.08, 0.08, 0.07), true)
        draw_rect(Rect2(CAPTURE_CENTER.x - 48, CAPTURE_CENTER.y + 44, 96.0 * capture_progress / 100.0, 8), FRIENDLY, true)

func _draw_squad(squad: Dictionary, selected: bool) -> void:
    var p: Vector2 = squad["pos"]
    var alive := _living_count(squad)
    if selected:
        draw_arc(p, 35, 0, TAU, 40, Color(0.42, 0.95, 0.75), 2.5)
    draw_circle(p, 23, Color(0.02, 0.04, 0.035, 0.8))
    draw_circle(p, 18, FRIENDLY if alive > 0 else Color(0.3, 0.3, 0.3))
    draw_circle(p + Vector2(0, -3), 7, Color(0.08, 0.17, 0.14))
    draw_string(ThemeDB.fallback_font, p + Vector2(-20, 42), "%s %d" % [squad["name"], alive], HORIZONTAL_ALIGNMENT_LEFT, 130, 12, Color(0.82, 0.94, 0.85))
    if squad["order"] == "ЗАХВАТ":
        draw_line(p, CAPTURE_CENTER, Color(0.3, 0.8, 0.65, 0.4), 1.5)

func _input(event: InputEvent) -> void:
    # Desktop/editor convenience: keyboard camera movement and zoom.
    if event is InputEventKey and event.pressed:
        var step := 45.0
        if event.keycode == KEY_W:
            camera.position.y -= step
        elif event.keycode == KEY_S:
            camera.position.y += step
        elif event.keycode == KEY_A:
            camera.position.x -= step
        elif event.keycode == KEY_D:
            camera.position.x += step
        elif event.keycode == KEY_Q:
            camera.zoom *= Vector2(1.1, 1.1)
        elif event.keycode == KEY_E:
            camera.zoom *= Vector2(0.9, 0.9)

func _draw_unit(pos: Vector2, unit_color: Color, label: String) -> void:
    draw_circle(pos, 19.0, Color(0.03, 0.025, 0.025, 0.85))
    draw_circle(pos, 14.0, unit_color)
    draw_circle(pos + Vector2(0, -2), 5.0, Color(0.16, 0.06, 0.05))
    draw_arc(pos, 22.0, 0.0, TAU, 32, unit_color.lightened(0.25), 2.0)
    draw_string(
        ThemeDB.fallback_font,
        pos + Vector2(-5, 35),
        label,
        HORIZONTAL_ALIGNMENT_LEFT,
        30,
        14,
        Color(1.0, 0.72, 0.65)
    )
