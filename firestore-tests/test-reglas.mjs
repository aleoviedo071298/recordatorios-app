// Pruebas de firestore.rules contra Firebase Emulator Suite.
// Usa el proyecto de demostración "demo-recordatorios": nunca toca el
// proyecto real. Se ejecuta con: npm test (desde esta carpeta).

const PROYECTO = "demo-recordatorios";
const HOST = process.env.FIRESTORE_EMULATOR_HOST ?? "127.0.0.1:8080";
const BASE = `http://${HOST}/v1/projects/${PROYECTO}/databases/(default)/documents`;

// El emulador acepta tokens sin firmar: alcanza para simular cada cuenta.
function token(uid) {
  const b64 = (o) => Buffer.from(JSON.stringify(o)).toString("base64url");
  const ahora = Math.floor(Date.now() / 1000);
  return `${b64({ alg: "none", typ: "JWT" })}.${b64({
    iss: `https://securetoken.google.com/${PROYECTO}`,
    aud: PROYECTO,
    sub: uid,
    user_id: uid,
    iat: ahora,
    exp: ahora + 3600,
    auth_time: ahora,
    firebase: { sign_in_provider: "password", identities: {} },
  })}.`;
}

function campos(datos) {
  const fields = {};
  for (const [clave, valor] of Object.entries(datos)) {
    if (typeof valor === "string") fields[clave] = { stringValue: valor };
    else if (typeof valor === "boolean") fields[clave] = { booleanValue: valor };
    else fields[clave] = { integerValue: String(valor) };
  }
  return { fields };
}

function recordatorio(extra = {}) {
  return {
    titulo: "Entregar TP",
    descripcion: "",
    categoria: "Estudio",
    prioridad: "Alta",
    estado: "Pendiente",
    fecha: 1764000000000,
    eliminado: false,
    versionRemota: 1,
    ultimaOperacionId: "op-1",
    ...extra,
  };
}

async function pedir(metodo, ruta, uid, cuerpo) {
  const headers = { "Content-Type": "application/json" };
  if (uid) headers.Authorization = `Bearer ${token(uid)}`;
  const respuesta = await fetch(`${BASE}/${ruta}`, {
    method: metodo,
    headers,
    body: cuerpo ? JSON.stringify(campos(cuerpo)) : undefined,
  });
  return respuesta.status;
}

const crear = (uid, duenio, id, datos) =>
  pedir("POST", `users/${duenio}/reminders?documentId=${id}`, uid, datos);
const reemplazar = (uid, duenio, id, datos) =>
  pedir("PATCH", `users/${duenio}/reminders/${id}`, uid, datos);
const leer = (uid, duenio, id) => pedir("GET", `users/${duenio}/reminders/${id}`, uid);
const borrar = (uid, duenio, id) => pedir("DELETE", `users/${duenio}/reminders/${id}`, uid);

let fallas = 0;
async function caso(nombre, accion, esperado) {
  const estado = await accion();
  const ok = esperado === "permitido" ? estado === 200 : estado === 403;
  if (!ok) fallas++;
  console.log(`${ok ? "OK  " : "FALLA"} ${nombre} -> HTTP ${estado} (esperado: ${esperado})`);
}

console.log(`Probando firestore.rules en ${HOST}\n`);

// Cuenta dueña
await caso("Ana crea su recordatorio (versión 1)", () => crear("ana", "ana", "r1", recordatorio()), "permitido");
await caso("Ana lee su recordatorio", () => leer("ana", "ana", "r1"), "permitido");
await caso(
  "Ana actualiza subiendo la versión a 2",
  () => reemplazar("ana", "ana", "r1", recordatorio({ titulo: "Entregar TP final", versionRemota: 2, ultimaOperacionId: "op-2" })),
  "permitido"
);
await caso(
  "Ana marca el borrado lógico (versión 3)",
  () => reemplazar("ana", "ana", "r1", recordatorio({ eliminado: true, versionRemota: 3, ultimaOperacionId: "op-3" })),
  "permitido"
);

// Aislamiento entre cuentas
await caso("Beto lee un recordatorio de Ana", () => leer("beto", "ana", "r1"), "denegado");
await caso(
  "Beto modifica un recordatorio de Ana",
  () => reemplazar("beto", "ana", "r1", recordatorio({ versionRemota: 4, ultimaOperacionId: "op-b" })),
  "denegado"
);
await caso("Beto crea un documento en la colección de Ana", () => crear("beto", "ana", "r2", recordatorio()), "denegado");
await caso("Sin sesión no se puede leer", () => leer(null, "ana", "r1"), "denegado");
await caso("Sin sesión no se puede escribir", () => crear(null, "ana", "r3", recordatorio()), "denegado");

// Control de versión y validación de datos
await caso(
  "Actualizar sin subir la versión (sobrescritura concurrente)",
  () => reemplazar("ana", "ana", "r1", recordatorio({ versionRemota: 3, ultimaOperacionId: "op-x" })),
  "denegado"
);
await caso("Crear con versión distinta de 1", () => crear("ana", "ana", "r4", recordatorio({ versionRemota: 5 })), "denegado");
await caso("Crear con un campo no permitido", () => crear("ana", "ana", "r5", recordatorio({ admin: true })), "denegado");
await caso("Crear con una categoría inválida", () => crear("ana", "ana", "r6", recordatorio({ categoria: "Otra" })), "denegado");
await caso("Crear con título vacío", () => crear("ana", "ana", "r7", recordatorio({ titulo: "" })), "denegado");
await caso("Borrar físicamente un documento", () => borrar("ana", "ana", "r1"), "denegado");
await caso(
  "Escribir fuera de users/{uid}/reminders",
  () => pedir("POST", "otra_coleccion?documentId=x", "ana", { dato: "x" }),
  "denegado"
);

console.log(`\n${fallas === 0 ? "Todas las pruebas pasaron." : `${fallas} prueba(s) fallaron.`}`);
process.exit(fallas === 0 ? 0 : 1);
