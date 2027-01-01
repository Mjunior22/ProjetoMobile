extends Node2D

# No celular, troque pelo IP do seu PC na rede local
const URL := "ws://192.168.1.12:8080/game"
const TILE := 36
const ORIGIN := Vector2(18, 40)

var socket := WebSocketPeer.new()
var room := Vector2i(9, 11)
var player = null
var monsters := []
var loot_window: PanelContainer
var loot_text: Label
var status: Label
var held := ""
var screen := "login"
var login: VBoxContainer
var user_input: LineEdit
var password_input: LineEdit
var login_error: Label
var hunt_id := ""
var home: VBoxContainer
var home_text: Label
var sword_button: Button
var wolves_button: Button
var level := 0
var xp_ratio := 0.0
var auto_button: Button
var repeat_button: Button
var auto_potion_button: Button
var exit_button: Button
var notice: AcceptDialog
var credentials := {}
var logged := false
var needs_login := false
var ping_time := 0.0
var retry_time := 0.0
var potion_button: Button
var hunt_buttons: Array[Button] = []

func _ready() -> void:
	status = Label.new()
	status.position = Vector2(12, 8)
	add_child(status)
	_button("▲", Vector2(150, 460), "up")
	_button("◀", Vector2(80, 520), "left")
	_button("▶", Vector2(220, 520), "right")
	_button("▼", Vector2(150, 580), "down")
	potion_button = _make_button(self, "Poção", func(): _send("potion"))
	potion_button.position = Vector2(266, 580)
	_create_home()
	_create_login()
	home.visible = false
	potion_button.visible = false
	for b in hunt_buttons:
		b.visible = false
	_create_loot_window()
	exit_button = _make_button(self, "Sair", func(): _send("home"))
	exit_button.position = Vector2(268, 2)
	exit_button.visible = false
	notice = AcceptDialog.new()
	notice.title = "Treino offline"
	add_child(notice)
	socket.connect_to_url(URL)

func _button(text: String, pos: Vector2, dir: String) -> void:
	var b := Button.new()
	b.text = text
	b.position = pos
	b.size = Vector2(60, 52)
	b.button_down.connect(func(): held = dir)
	b.button_up.connect(func(): held = "")
	add_child(b)
	hunt_buttons.append(b)

func _process(_delta: float) -> void:
	socket.poll()
	if socket.get_ready_state() != WebSocketPeer.STATE_OPEN:
		status.text = "Sem conexão"
		_reconnect(_delta)
		return
	if needs_login:
		needs_login = false
		socket.send_text(JSON.stringify(credentials))
	ping_time += _delta
	if ping_time >= 5.0:
		ping_time = 0.0
		_send("ping")
	while socket.get_available_packet_count() > 0:
		var msg = JSON.parse_string(socket.get_packet().get_string_from_utf8())
		if msg is Dictionary and msg.get("type") == "error":
			login_error.text = msg.text
			home.visible = false
			logged = false
			login.visible = true
		if msg is Dictionary and msg.get("type") == "notice":
			notice.dialog_text = msg.text
			notice.popup_centered()
		if msg is Dictionary and msg.get("type") == "bye":
			logged = false
			socket.close()
			socket.poll()
			get_tree().quit()
		if msg is Dictionary and msg.get("type") == "kicked":
			logged = false
			login.visible = true
			home.visible = false
			screen = "login"
			loot_window.visible = false
			exit_button.visible = false
			potion_button.visible = false
			for b in hunt_buttons:
				b.visible = false
			login_error.text = "Conta aberta em outro aparelho"
		if msg is Dictionary and msg.get("type") == "state":
			login.visible = false
			logged = true
			room = Vector2i(int(msg.width), int(msg.height))
			player = msg.player
			monsters = msg.monsters
			_update_screen(msg)
			for hit in msg.hits:
				_damage(_cell(hit), int(hit.damage))
			_show_result(msg.result)
			queue_redraw()
	if held != "":
		socket.send_text(JSON.stringify({"type": "move", "dir": held}))

func _cell(c: Dictionary) -> Vector2:
	return ORIGIN + Vector2(c.x, c.y) * TILE

func _damage(pos: Vector2, value: int) -> void:
	_damage_text(pos, str(value), Color.RED)

func _damage_text(pos: Vector2, text: String, color: Color) -> void:
	var label := Label.new()
	label.text = text
	label.position = pos + Vector2(8, -8)
	label.modulate = color
	add_child(label)
	var tween := create_tween()
	tween.tween_property(label, "position:y", label.position.y - 24, 0.8)
	tween.tween_callback(label.queue_free)

func _draw() -> void:
	if screen != "hunt":
		return
	for x in room.x:
		for y in room.y:
			var shade := 0.25 if (x + y) % 2 == 0 else 0.3
			draw_rect(Rect2(ORIGIN + Vector2(x, y) * TILE, Vector2(TILE, TILE)), Color(shade, shade, shade))
	draw_rect(Rect2(18, 444, 324, 8), Color.BLACK)
	draw_rect(Rect2(18, 444, 324 * xp_ratio, 8), Color.DODGER_BLUE)
	if player != null:
		_creature(player, Color.GOLD)
	for m in monsters:
		_creature(m, Color.SADDLE_BROWN)

func _creature(c: Dictionary, color: Color) -> void:
	var pos := _cell(c)
	draw_rect(Rect2(pos + Vector2(6, 9), Vector2(24, 24)), color)
	var life: float = c.hp / c.max
	draw_rect(Rect2(pos + Vector2(4, 2), Vector2(28, 4)), Color.BLACK)
	draw_rect(Rect2(pos + Vector2(4, 2), Vector2(28 * life, 4)), Color.RED.lerp(Color.GREEN, life))

func _create_loot_window() -> void:
	loot_window = PanelContainer.new()
	loot_window.position = Vector2(40, 130)
	loot_window.custom_minimum_size = Vector2(280, 0)
	loot_window.z_index = 10
	loot_window.visible = false
	var box := VBoxContainer.new()
	loot_window.add_child(box)
	loot_text = Label.new()
	loot_text.horizontal_alignment = HORIZONTAL_ALIGNMENT_CENTER
	box.add_child(loot_text)
	_make_button(box, "Caçar de novo", func(): _send("hunt", hunt_id))
	_make_button(box, "Voltar à sala principal", func(): _send("home"))
	add_child(loot_window)

func _show_result(result) -> void:
	loot_window.visible = result != null
	if result == null:
		return
	held = ""
	if not result.victory:
		loot_text.text = "Você morreu!\nO loot foi perdido."
		return
	var lines := ["Wave concluída!", "", "Ouro: %d" % int(result.gold)]
	for item in result["items"]:
		lines.append("%s x%d" % [item, int(result["items"][item])])
	loot_text.text = "\n".join(lines)

func _send(type: String, id := "") -> void:
	socket.send_text(JSON.stringify({"type": type, "id": id}))

func _make_button(parent: Node, text: String, action: Callable) -> Button:
	var b := Button.new()
	b.text = text
	b.custom_minimum_size = Vector2(80, 36)
	b.pressed.connect(action)
	parent.add_child(b)
	return b

func _create_home() -> void:
	home = VBoxContainer.new()
	home.position = Vector2(30, 40)
	home.custom_minimum_size = Vector2(300, 0)
	home_text = Label.new()
	home.add_child(home_text)
	_make_button(home, "Hunt: Ratos", func(): _send("hunt", "rats"))
	wolves_button = _make_button(home, "Hunt: Lobos (level 3)", func(): _send("hunt", "wolves"))
	_make_button(home, "Vender todo o loot", func(): _send("sell"))
	_make_button(home, "Comprar poção (20)", func(): _send("buy", "potion"))
	var toggles := _row()
	auto_button = _make_button(toggles, "Auto-caça", func(): _send("config", "auto"))
	repeat_button = _make_button(toggles, "Repetir", func(): _send("config", "repeat"))
	auto_potion_button = _make_button(home, "Poção automática", func(): _send("config", "potion"))
	sword_button = _make_button(home, "Melhorar espada", func(): _send("buy", "sword"))
	var title := Label.new()
	title.text = "Treinar offline e sair:"
	home.add_child(title)
	var training := _row()
	_make_button(training, "Espada", func(): _send("train", "sword"))
	_make_button(training, "Escudo", func(): _send("train", "shield"))
	for row in [toggles, training]:
		for b in row.get_children():
			b.size_flags_horizontal = Control.SIZE_EXPAND_FILL
	add_child(home)

func _update_screen(msg: Dictionary) -> void:
	screen = msg.screen
	if level > 0 and int(msg.level) > level and screen == "hunt":
		_damage_text(_cell(msg.player), "Level up!", Color.AQUA)
	level = int(msg.level)
	xp_ratio = msg.xp / msg.xpNext
	wolves_button.disabled = level < 3
	var fighting := screen == "hunt"
	home.visible = not fighting
	exit_button.visible = fighting
	auto_button.text = "Auto-caça: %s" % ("SIM" if msg.autoHunt else "NÃO")
	repeat_button.text = "Repetir: %s" % ("NÃO" if msg.repeatCount == 0 else "%dx" % int(msg.repeatCount))
	auto_potion_button.text = "Poção automática: %s" % ("NÃO" if msg.potionPct == 0 else "abaixo de %d%%" % int(msg.potionPct))
	potion_button.visible = fighting
	potion_button.text = "Poção %d" % int(msg.potions)
	for b in hunt_buttons:
		b.visible = fighting
	if fighting:
		hunt_id = msg.hunt
		status.text = "Level %d  |  Monstros: %d" % [level, int(msg.left)]
		if msg.runs > 1:
			status.text += "  |  %d/%d" % [int(msg.run), int(msg.runs)]
		return
	held = ""
	status.text = "Sala principal"
	sword_button.text = "Melhorar espada (%d)" % int(msg.swordPrice)
	var text := "Ouro: %d   Poções: %d   Espada: nível %d\n\nDepot:" % [int(msg.gold), int(msg.potions), int(msg.sword)]
	for item in msg["depot"]:
		text += "\n  %s x%d" % [item, int(msg["depot"][item])]
	if msg["depot"].is_empty():
		text += "\n  (vazio)"
	text = "Level %d  (XP %d/%d)\nEspada: skill %d   Escudo: skill %d\n" % [level, int(msg.xp), int(msg.xpNext), int(msg.swordSkill), int(msg.shieldSkill)] + text
	home_text.text = ("[VIP]  " if msg.vip else "") + text

func _create_login() -> void:
	login = VBoxContainer.new()
	login.position = Vector2(40, 160)
	login.custom_minimum_size = Vector2(280, 0)
	user_input = LineEdit.new()
	user_input.placeholder_text = "Usuário"
	login.add_child(user_input)
	password_input = LineEdit.new()
	password_input.placeholder_text = "Senha"
	password_input.secret = true
	login.add_child(password_input)
	_make_button(login, "Entrar", func(): _authenticate("login"))
	_make_button(login, "Criar conta", func(): _authenticate("register"))
	login_error = Label.new()
	login.add_child(login_error)
	add_child(login)

func _authenticate(type: String) -> void:
	if socket.get_ready_state() == WebSocketPeer.STATE_OPEN:
		login_error.text = ""
		credentials = {"type": "login", "user": user_input.text, "password": password_input.text}
		socket.send_text(JSON.stringify({"type": type, "user": user_input.text, "password": password_input.text}))

func _reconnect(delta: float) -> void:
	retry_time += delta
	if socket.get_ready_state() != WebSocketPeer.STATE_CLOSED or retry_time < 2.0:
		return
	retry_time = 0.0
	needs_login = logged
	socket = WebSocketPeer.new()
	socket.connect_to_url(URL)

func _notification(what: int) -> void:
	# Em segundo plano o jogo desconecta, e o servidor passa a contar o tempo offline
	if what == NOTIFICATION_APPLICATION_PAUSED:
		socket.close()
		socket.poll()

func _row() -> HBoxContainer:
	var row := HBoxContainer.new()
	home.add_child(row)
	return row
