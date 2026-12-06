package com.example.AppSegurity;

import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.time.Duration;
import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

import com.example.AppSegurity.Enums.EstadoUsuario;
import com.example.AppSegurity.Models.Estudiante;
import com.example.AppSegurity.Models.Profesor;
import com.example.AppSegurity.Repositorys.AlertaEvidenciaRepository;
import com.example.AppSegurity.Repositorys.EstudianteRepository;
import com.example.AppSegurity.Repositorys.ExamenRepository;
import com.example.AppSegurity.Repositorys.ProfesorRepository;
import com.example.AppSegurity.Repositorys.SesionSupervisionRepository;
import com.example.AppSegurity.Services.EmailService;
import com.example.AppSegurity.Sub_Clases.Materia;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Ejecuta la colección de Bruno (contenido/documentación_API) contra el servidor REAL (HTTP de verdad, JWT reales).
 *
 * Es la prueba de que la documentación dice lo que el servidor hace: cada petición documentada se envía en el orden de
 * la colección, se guardan las variables que captura (tokens, código de examen, PIN, sesión...) y se comprueban sus
 * validaciones (`assert { ... }`). Entiende el subconjunto de Bruno que usa la colección: `vars:post-response`, `assert`
 * (eq, neq, gt, gte, lt, lte, contains, isString, isNumber, isArray, isDefined) y los `{{variables}}` de entorno.
 *
 * Usa la base de datos SEPARADA app_supervision_test y no envía correos (EmailService es un doble). Si la carpeta de la
 * colección no existe (por ejemplo en el repositorio solo del backend) la prueba se omite.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = {
		"SEEDERS_ENABLED=false",
		"spring.mongodb.uri=mongodb://localhost:27017/app_supervision_test",
		"spring.data.mongodb.uri=mongodb://localhost:27017/app_supervision_test"})
class ColeccionBrunoTests {

	private static final Path COLECCION = Paths.get("..", "contenido", "documentación_API");
	private static final JsonMapper JSON = JsonMapper.builder().build();
	private static final Pattern VARIABLE = Pattern.compile("\\{\\{([^}]+)}}");

	@Value("${local.server.port}") private int puerto;
	@Autowired private PasswordEncoder codificador;
	@Autowired private ProfesorRepository profesores;
	@Autowired private EstudianteRepository estudiantes;
	@Autowired private ExamenRepository examenes;
	@Autowired private SesionSupervisionRepository sesiones;
	@Autowired private AlertaEvidenciaRepository alertas;
	@MockitoBean private EmailService emailService;            // nunca se envían correos reales

	private Set<String> profesoresAntes, estudiantesAntes, examenesAntes, sesionesAntes, alertasAntes;

	// ------------------------------------------------------------------ datos de partida (equivalen a los del seeder local)
	@BeforeEach
	void preparar() {
		profesoresAntes = profesores.findAll().stream().map(Profesor::getCodigoProfesor).collect(Collectors.toSet());
		estudiantesAntes = estudiantes.findAll().stream().map(Estudiante::getEstudianteId).collect(Collectors.toSet());
		examenesAntes = examenes.findAll().stream().map(e -> e.getCodigoExamen()).collect(Collectors.toSet());
		sesionesAntes = sesiones.findAll().stream().map(s -> s.getSesionId()).collect(Collectors.toSet());
		alertasAntes = alertas.findAll().stream().map(a -> a.getIdAlerta()).collect(Collectors.toSet());

		crearDocente("PROF-BRU-001", "docente.bruno@test.co", "Docente2026x", null);
		crearDocente("ADMIN-BRU-01", "admin.bruno@test.co", "Admin2026xyz", "SUPERADMIN");
		Estudiante e = new Estudiante();
		e.setEstudianteId("EST-BRU-001");
		e.setNombre("Carlos");
		e.setApellidos("Prueba");
		e.setCedula("1010101010");
		e.setEmail("estudiante.bruno@test.co");
		e.setPasswordHash(codificador.encode("Estudiante2026x"));
		e.setEstadoUsuario(EstadoUsuario.ACTIVO);
		Materia m = new Materia();
		m.setCodigoMateria("SIS-401");
		m.setNombreMateria("Bases de Datos");
		e.setMateriasInscritas(new ArrayList<>(List.of(m)));
		estudiantes.save(e);
	}

	private void crearDocente(String codigo, String correo, String clave, String rol) {
		Profesor p = new Profesor();
		p.setCodigoProfesor(codigo);
		p.setNombre("Docente");
		p.setApellidos("Bruno");
		p.setCedula("99" + codigo.hashCode());
		p.setEmailInstitucional(correo);
		p.setPasswordHash(codificador.encode(clave));
		p.setEstado(EstadoUsuario.ACTIVO);
		p.setRol(rol);
		profesores.save(p);
	}

	@AfterEach
	void limpiar() {
		alertas.findAll().stream().filter(a -> !alertasAntes.contains(a.getIdAlerta())).forEach(alertas::delete);
		sesiones.findAll().stream().filter(s -> !sesionesAntes.contains(s.getSesionId())).forEach(sesiones::delete);
		examenes.findAll().stream().filter(x -> !examenesAntes.contains(x.getCodigoExamen())).forEach(examenes::delete);
		estudiantes.findAll().stream().filter(x -> !estudiantesAntes.contains(x.getEstudianteId())).forEach(estudiantes::delete);
		profesores.findAll().stream().filter(x -> !profesoresAntes.contains(x.getCodigoProfesor())).forEach(profesores::delete);
	}

	// ------------------------------------------------------------------ la prueba
	@Test
	void laColeccionDeBrunoSeCumpleContraElServidorReal() throws Exception {
		assumeTrue(Files.isDirectory(COLECCION), "No está la carpeta de la colección de Bruno: prueba omitida");

		Map<String, String> vars = new HashMap<>();
		vars.put("baseUrl", "http://localhost:" + puerto);
		vars.put("emailProfesor", "docente.bruno@test.co");
		vars.put("passwordProfesor", "Docente2026x");
		vars.put("emailAdmin", "admin.bruno@test.co");
		vars.put("passwordAdmin", "Admin2026xyz");
		vars.put("emailEstudiante", "estudiante.bruno@test.co");
		vars.put("passwordEstudiante", "Estudiante2026x");
		vars.put("materiaCodigo", "SIS-401");
		// Lo mismo que calcula el script:pre-request de "Crear examen" cuando se corre en Bruno
		LocalDateTime ahora = LocalDateTime.now().truncatedTo(ChronoUnit.SECONDS);
		vars.put("horaInicio", ahora.minusHours(1).toString());
		vars.put("horaFin", ahora.plusHours(2).toString());

		List<Peticion> peticiones = leerColeccion();
		assertTrue(peticiones.size() >= 50, "La colección debería tener decenas de peticiones, hay " + peticiones.size());

		HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(10)).build();
		List<String> fallos = new ArrayList<>();
		int ok = 0;
		for (Peticion p : peticiones) {
			if ("Apelaciones".equals(p.carpeta()) && "Solicitar apelación".equals(p.nombre())) {
				String sid = vars.get("sesionId");
				if (sid != null) {
					sesiones.findById(sid).ifPresent(s -> {
						s.setEstadoSesion(com.example.AppSegurity.Enums.EstadoSesion.ANULADA);
						sesiones.save(s);
					});
				}
			}
			String falla = ejecutar(http, p, vars);
			if (falla == null) ok++;
			else fallos.add(p.etiqueta() + " -> " + falla);
		}
		System.out.println("[BRUNO] " + ok + " de " + peticiones.size() + " peticiones cumplen lo documentado");
		assertTrue(fallos.isEmpty(), "Peticiones que NO cumplen lo documentado:\n  " + String.join("\n  ", fallos));
	}

	// ------------------------------------------------------------------ lectura de la colección
	private record Peticion(String carpeta, int seqCarpeta, int seq, String nombre, String metodo, String url, String autenticacion,
			String cuerpo, Map<String, String> cabeceras, String token, Map<String, String> postVars, List<String> validaciones) {
		String etiqueta() { return carpeta + "/" + nombre; }
	}

	private static List<Peticion> leerColeccion() throws IOException {
		List<Peticion> todas = new ArrayList<>();
		try (Stream<Path> dirs = Files.list(COLECCION)) {
			for (Path dir : (Iterable<Path>) dirs.filter(Files::isDirectory)::iterator) {
				Path carpetaBru = dir.resolve("folder.bru");
				if (!Files.exists(carpetaBru)) continue;
				int seqCarpeta = Integer.parseInt(bloques(carpetaBru).get("meta").get(0).replaceAll("(?s).*seq:\\s*(\\d+).*", "$1"));
				try (Stream<Path> archivos = Files.list(dir)) {
					for (Path f : (Iterable<Path>) archivos.filter(x -> x.toString().endsWith(".bru") && !x.getFileName().toString().equals("folder.bru"))::iterator) {
						todas.add(interpretar(dir.getFileName().toString(), seqCarpeta, f));
					}
				}
			}
		}
		todas.sort(Comparator.comparingInt(Peticion::seqCarpeta).thenComparingInt(Peticion::seq));
		return todas;
	}

	/** Devuelve cada bloque `nombre { ... }` del archivo (el contenido de cada uno, sin las llaves). */
	private static Map<String, List<String>> bloques(Path archivo) throws IOException {
		Map<String, List<String>> res = new LinkedHashMap<>();
		String actual = null;
		StringBuilder cuerpo = null;
		for (String linea : Files.readAllLines(archivo, StandardCharsets.UTF_8)) {
			if (actual == null) {
				Matcher m = Pattern.compile("^([A-Za-z0-9:_\\-]+)\\s*\\{\\s*$").matcher(linea);
				if (m.matches()) { actual = m.group(1); cuerpo = new StringBuilder(); }
			} else if (linea.equals("}")) {
				res.computeIfAbsent(actual, k -> new ArrayList<>()).add(cuerpo.toString());
				actual = null;
			} else {
				cuerpo.append(linea).append('\n');
			}
		}
		return res;
	}

	private static Map<String, String> clavesValor(String bloque) {
		Map<String, String> m = new LinkedHashMap<>();
		for (String l : bloque.split("\n")) {
			String t = l.trim();
			int i = t.indexOf(':');
			if (t.isEmpty() || i < 0) continue;
			m.put(t.substring(0, i).trim(), t.substring(i + 1).trim());
		}
		return m;
	}

	private static Peticion interpretar(String carpeta, int seqCarpeta, Path f) throws IOException {
		Map<String, List<String>> b = bloques(f);
		Map<String, String> meta = clavesValor(b.get("meta").get(0));
		String metodo = Stream.of("get", "post", "put", "delete", "patch").filter(b::containsKey).findFirst().orElseThrow();
		Map<String, String> verbo = clavesValor(b.get(metodo).get(0));
		String cuerpo = b.containsKey("body:json") ? sinSangria(b.get("body:json").get(0))
				: b.containsKey("body:text") ? sinSangria(b.get("body:text").get(0)).strip() : null;
		Map<String, String> cabeceras = b.containsKey("headers") ? clavesValor(b.get("headers").get(0)) : Map.of();
		String token = b.containsKey("auth:bearer") ? clavesValor(b.get("auth:bearer").get(0)).get("token") : null;
		Map<String, String> post = b.containsKey("vars:post-response") ? clavesValor(b.get("vars:post-response").get(0)) : Map.of();
		List<String> val = b.containsKey("assert") ? List.of(b.get("assert").get(0).split("\n")).stream().map(String::trim).filter(s -> !s.isEmpty()).toList() : List.of();
		return new Peticion(carpeta, seqCarpeta, Integer.parseInt(meta.get("seq")), meta.get("name"), metodo.toUpperCase(),
				verbo.get("url"), verbo.get("auth"), cuerpo, cabeceras, token, post, val);
	}

	private static String sinSangria(String texto) {
		return Stream.of(texto.split("\n", -1)).map(l -> l.startsWith("  ") ? l.substring(2) : l).collect(Collectors.joining("\n"));
	}

	// ------------------------------------------------------------------ ejecución
	private static String sustituir(String texto, Map<String, String> vars) {
		if (texto == null) return null;
		Matcher m = VARIABLE.matcher(texto);
		StringBuilder sb = new StringBuilder();
		while (m.find()) {
			String nombre = m.group(1).trim();
			String valor = switch (nombre) {
				case "$timestamp" -> String.valueOf(System.currentTimeMillis() / 1000);
				case "$randomInt" -> String.valueOf((int) (Math.random() * 1000));
				default -> vars.get(nombre);
			};
			if (valor == null) valor = m.group();           // variable sin definir: se deja tal cual y el servidor la rechazará
			m.appendReplacement(sb, Matcher.quoteReplacement(valor));
		}
		m.appendTail(sb);
		return sb.toString();
	}

	/** Devuelve null si la petición cumple lo documentado, o el motivo del fallo. */
	private String ejecutar(HttpClient http, Peticion p, Map<String, String> vars) {
		try {
			HttpRequest.Builder rb = HttpRequest.newBuilder(URI.create(sustituir(p.url(), vars).replace(" ", "%20")))
					.timeout(Duration.ofSeconds(30));
			p.cabeceras().forEach((k, v) -> rb.header(k, sustituir(v, vars)));
			if (p.token() != null) rb.header("Authorization", "Bearer " + sustituir(p.token(), vars));
			HttpRequest.BodyPublisher cuerpo = HttpRequest.BodyPublishers.noBody();
			if (p.cuerpo() != null) {
				if (p.cabeceras().keySet().stream().noneMatch(k -> k.equalsIgnoreCase("Content-Type"))) rb.header("Content-Type", "application/json");
				cuerpo = HttpRequest.BodyPublishers.ofString(sustituir(p.cuerpo(), vars), StandardCharsets.UTF_8);
			}
			HttpResponse<String> r = http.send(rb.method(p.metodo(), cuerpo).build(), HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));

			JsonNode json = null;
			try { json = JSON.readTree(r.body()); } catch (Exception ignorada) { /* cuerpo de texto plano */ }

			for (Map.Entry<String, String> v : p.postVars().entrySet()) {
				JsonNode nodo = evaluar(v.getValue(), r.statusCode(), r.body(), json);
				if (!nodo.isMissingNode() && !nodo.isNull()) vars.put(v.getKey(), nodo.isTextual() ? nodo.asText() : nodo.toString());
			}
			List<String> malas = new ArrayList<>();
			for (String linea : p.validaciones()) {
				String falla = comprobar(linea, r.statusCode(), r.body(), json);
				if (falla != null) malas.add(falla);
			}
			if (malas.isEmpty()) return null;
			String cuerpoCorto = r.body().length() > 300 ? r.body().substring(0, 300) + "..." : r.body();
			return String.join("; ", malas) + "  [HTTP " + r.statusCode() + " " + cuerpoCorto.replace("\n", " ") + "]";
		} catch (Exception e) {
			return "excepción: " + e;
		}
	}

	/** Evalúa `res.status`, `res.body`, `res.body.a.b[0].c` y `res.body.lista.length`. */
	private static JsonNode evaluar(String ruta, int estado, String cuerpo, JsonNode json) {
		if (ruta.equals("res.status")) return JSON.getNodeFactory().numberNode(estado);
		if (ruta.equals("res.body")) return json != null ? json : JSON.getNodeFactory().stringNode(cuerpo);
		if (!ruta.startsWith("res.body")) return JSON.missingNode();
		JsonNode nodo = json == null ? JSON.missingNode() : json;
		Matcher m = Pattern.compile("\\.([A-Za-z_][A-Za-z0-9_]*)|\\[(\\d+)]").matcher(ruta.substring("res.body".length()));
		while (m.find()) {
			if (m.group(1) != null) {
				if (m.group(1).equals("length") && (nodo.isArray() || nodo.isTextual())) {
					return JSON.getNodeFactory().numberNode(nodo.isArray() ? nodo.size() : nodo.asText().length());
				}
				nodo = nodo.path(m.group(1));
			} else {
				nodo = nodo.path(Integer.parseInt(m.group(2)));
			}
		}
		return nodo;
	}

	private static String comprobar(String linea, int estado, String cuerpo, JsonNode json) {
		int i = linea.indexOf(':');
		String ruta = linea.substring(0, i).trim();
		String resto = linea.substring(i + 1).trim();
		String op = resto.contains(" ") ? resto.substring(0, resto.indexOf(' ')) : resto;
		String esperado = resto.contains(" ") ? resto.substring(resto.indexOf(' ') + 1).trim().replaceAll("^\"|\"$", "") : "";
		JsonNode n = evaluar(ruta, estado, cuerpo, json);
		boolean cumple;
		switch (op) {
			case "eq" -> cumple = igual(n, esperado);
			case "neq" -> cumple = !igual(n, esperado);
			case "gt" -> cumple = n.isNumber() && n.asDouble() > Double.parseDouble(esperado);
			case "gte" -> cumple = n.isNumber() && n.asDouble() >= Double.parseDouble(esperado);
			case "lt" -> cumple = n.isNumber() && n.asDouble() < Double.parseDouble(esperado);
			case "lte" -> cumple = n.isNumber() && n.asDouble() <= Double.parseDouble(esperado);
			case "contains" -> cumple = (n.isTextual() ? n.asText() : n.toString()).contains(esperado);
			case "isString" -> cumple = n.isTextual();
			case "isNumber" -> cumple = n.isNumber();
			case "isArray" -> cumple = n.isArray();
			case "isDefined" -> cumple = !n.isMissingNode() && !n.isNull();
			default -> { return "operador no soportado por la prueba: " + linea; }
		}
		return cumple ? null : "«" + linea + "» no se cumple (valor real: " + (n.isMissingNode() ? "<ausente>" : n.toString()) + ")";
	}

	private static boolean igual(JsonNode n, String esperado) {
		if (n.isMissingNode() || n.isNull()) return false;
		if (n.isNumber()) { try { return n.asDouble() == Double.parseDouble(esperado); } catch (NumberFormatException e) { return false; } }
		if (n.isBoolean()) return n.asBoolean() == Boolean.parseBoolean(esperado) && (esperado.equals("true") || esperado.equals("false"));
		return n.asText().equals(esperado);
	}
}
