# Aplicación de gestión para gimnasio: Historias de usuario

**Versión:** 1.0
**Fecha:** 09/12/2026
**Estado:** Borrador para revisión

---

## 1. Resumen

Aplicación para gestionar un gimnasio con tres tipos de usuario:

- **Socio (usuario):** se registra con fotos, paga su membresía con Mercado Pago, consulta el vencimiento de su plan y su historial de asistencias. En la v1.0 ingresa al gimnasio de forma manual autorizada por el manager (el reconocimiento facial biométrico queda fuera de alcance).
- **Manager:** controla el ingreso de personas y registra cobros en caja (efectivo y otros medios).
- **Administrador:** ve estadísticas e informes financieros, registra gastos y crea usuarios manager.

---

## 2. Roles y permisos

| Funcionalidad | Socio | Manager | Administrador |
|---|:---:|:---:|:---:|
| Registrarse y cargar fotos | ✅ | ❌ | ❌ |
| Pagar membresía (Mercado Pago) | ✅ | ❌ | ❌ |
| Ver estado y vencimiento de su membresía | ✅ | ❌ | ✅ |
| Ver su historial de ingresos (fecha y hora) | ✅ | ❌ | ✅ |
| Controlar ingresos (manual y facial) | ❌ | ✅ | ✅ |
| Registrar cobros en caja (efectivo y otros medios) | ❌ | ✅ | ✅ |
| Ver estadísticas | ❌ | ❌ | ✅ |
| Ver informes financieros | ❌ | ❌ | ✅ |
| Registrar y consultar gastos | ❌ | ❌ | ✅ |
| Crear y gestionar usuarios manager | ❌ | ❌ | ✅ |

---

## 3. Épicas

- **É1.** Registro y perfil de socio con fotos
- **É2.** Reconocimiento facial y control de acceso
- **É3.** Membresías y pagos con Mercado Pago
- **É4.** Caja del manager (cobros en efectivo y otros medios)
- **É5.** Registro de asistencias (fecha y hora)
- **É6.** Administración de usuarios manager
- **É7.** Estadísticas e informes financieros
- **É8.** Gastos del gimnasio
- **É9.** Seguridad, privacidad y datos biométricos

---

## 4. Historias de usuario

### É1. Registro y perfil de socio

**HU-01: Registro de socio**
> Como **socio**, quiero registrarme en la aplicación con mis datos personales, para tener una cuenta propia en el gimnasio.

**Criterios de aceptación:**
- [ ] El formulario pide nombre, apellido, DNI, fecha de nacimiento, teléfono, email y contraseña.
- [ ] El email y el DNI son únicos; si ya existen, se muestra un mensaje claro.
- [ ] Se debe aceptar el consentimiento de tratamiento de datos biométricos antes de continuar.
- [ ] Al completar el registro, la cuenta queda en estado **"Pendiente de fotos"** hasta cargar las fotos.

**HU-02: Carga de fotos para reconocimiento facial**
> Como **socio**, quiero tomarme varias fotos de mi rostro desde la app, para que el sistema pueda reconocerme al ingresar.

> **Nota (18/12/2026):** las fotos faciales se conservan con su consentimiento, pero el reconocimiento facial biométrico está fuera de alcance en la v1.0; no habilitan acceso automático.

**Criterios de aceptación:**
- [ ] La app solicita acceso a la cámara y permite tomar entre 3 y 5 fotos.
- [ ] La app valida que haya exactamente un rostro, bien iluminado y de frente; si no cumple, pide repetir la foto.
- [ ] El socio puede ver las fotos cargadas y reemplazarlas.
- [ ] Al menos una foto válida habilita el acceso facial; el estado pasa a **"Activo para ingreso facial"**.

**HU-03: Foto de perfil**
> Como **socio**, quiero tener una foto de perfil visible, para que el personal me identifique fácilmente.

**Criterios de aceptación:**
- [ ] Se puede subir una foto desde la galería o tomarla con la cámara.
- [ ] La foto se recorta automáticamente a formato cuadrado.

**HU-04: Inicio de sesión**
> Como **usuario**, quiero iniciar sesión con mi email y contraseña (o con código de recuperación), para acceder a mi cuenta de forma segura.

**Criterios de aceptación:**
- [ ] Existe la opción "Olvidé mi contraseña" con envío de enlace por email.
- [ ] Tras 5 intentos fallidos, la cuenta se bloquea temporalmente por 15 minutos.

---

### É2. Reconocimiento facial y control de acceso

**HU-05: Ingreso por reconocimiento facial**
> Como **socio**, quiero ingresar al gimnasio solo mostrando mi rostro a la cámara de la entrada, para no tener que llevar credencial ni usar el celular.

> **Nota (18/12/2026): fuera de alcance en la versión 1.0.** El ingreso de esta versión se resuelve de forma manual por el manager (`/access/scan`); la app permite cargar fotos faciales y gestionar consentimiento, pero no hay matching biométrico ni apertura automática de torniquete.

**Criterios de aceptación:**
- [ ] La cámara de la entrada identifica al socio en menos de 3 segundos.
- [ ] Si el socio tiene membresía **activa**, se abre el torniquete/puerta y se muestra su nombre y foto.
- [ ] Si la membresía está **vencida**, no se habilita el acceso y se muestra el mensaje "Membresía vencida".
- [ ] Si el rostro no coincide con ningún socio, se muestra "No reconocido" y se avisa al manager.
- [ ] Cada intento (exitoso o no) queda registrado.

**HU-06: Ingreso manual por el manager**
> Como **manager**, quiero habilitar el ingreso de un socio manualmente (buscándolo por nombre o DNI), para cuando el reconocimiento facial no funcione.

**Criterios de aceptación:**
- [ ] El manager puede buscar socios por nombre, apellido o DNI.
- [ ] Al habilitar el ingreso, se registra el usuario del manager que lo autorizó.
- [ ] Si la membresía está vencida, el sistema muestra una advertencia y pide confirmación especial (queda registrado).

**HU-07: Panel de ingresos en vivo**
> Como **manager**, quiero ver en tiempo real quién está entrando y quién está dentro del gimnasio, para controlar el aforo.

**Criterios de aceptación:**
- [ ] Se muestra la lista de ingresos del día con foto, nombre y hora.
- [ ] Se muestra el total de personas actualmente dentro del gimnasio.
- [ ] Se puede registrar la salida (manual o automática por reconocimiento facial en la salida).

---

### É3. Membresías y pagos con Mercado Pago

**HU-08: Ver planes disponibles**
> Como **socio**, quiero ver los planes de membresía disponibles con su precio y beneficios, para elegir el que me conviene.

**Criterios de aceptación:**
- [ ] Se listan los planes activos con nombre, precio mensual y descripción.
- [ ] Los planes se administran desde el panel del administrador.

**HU-09: Pagar membresía con Mercado Pago**
> Como **socio**, quiero pagar mi membresía mensual con Mercado Pago, para no tener que ir a la recepción a pagar.

**Criterios de aceptación:**
- [ ] Al elegir un plan, se redirige al checkout de Mercado Pago (tarjeta, dinero en cuenta, transferencia, etc.).
- [ ] Al aprobarse el pago, la membresía se activa o se extiende automáticamente.
- [ ] El socio recibe un comprobante por email y lo ve en la app.
- [ ] Si el pago queda pendiente o es rechazado, la membresía no cambia y el estado se informa al socio.
- [ ] La confirmación del pago llega por webhook de Mercado Pago; el sistema no confía solo en la redirección del navegador.

**HU-10: Débito automático mensual (suscripción)**
> Como **socio**, quiero autorizar un cobro mensual automático con Mercado Pago, para no tener que pagar cada mes manualmente.

**Criterios de aceptación:**
- [ ] El socio puede activar o cancelar la suscripción desde la app.
- [ ] Cada cobro mensual aprobado extiende la membresía un mes.
- [ ] Si un cobro falla, el socio recibe una notificación y se le da un período de gracia configurable (por defecto, 3 días).
- [ ] La cancelación no borra el historial de pagos.

**HU-11: Ver estado y vencimiento de mi membresía**
> Como **socio**, quiero ver cuándo empieza y cuándo termina mi membresía mensual, para saber cuánto tiempo me queda.

**Criterios de aceptación:**
- [ ] Se muestra el plan actual, fecha de inicio, fecha de vencimiento y días restantes.
- [ ] Se muestra el estado: **Activa**, **Por vencer** (7 días o menos) o **Vencida**.
- [ ] Se envía una notificación 7 días y 1 día antes del vencimiento.
- [ ] El período es mensual: si el pago se hace el 10 de un mes, el vencimiento es el 10 del mes siguiente.

**HU-12: Historial de pagos del socio**
> Como **socio**, quiero ver mis pagos anteriores, para tener control de lo que pagué.

**Criterios de aceptación:**
- [ ] Se listan fecha, monto, plan, medio de pago y estado de cada pago.
- [ ] Se puede descargar el comprobante en PDF.

---

### É4. Caja del manager

**HU-13: Registrar cobro en caja**
> Como **manager**, quiero registrar en caja un cobro de membresía hecho en persona (efectivo u otro medio), para que quede asentado en el sistema.

**Criterios de aceptación:**
- [ ] El manager busca al socio y selecciona el plan.
- [ ] Se puede elegir el medio de pago: **Efectivo**, **Tarjeta (POS)**, **Transferencia** u **Otro** (configurable por el administrador).
- [ ] Al confirmar, la membresía se activa o se extiende y el pago queda registrado con el usuario manager que lo cargó.
- [ ] Se puede emitir un comprobante simple (impreso o por email).

**HU-14: Cierre de caja del turno**
> Como **manager**, quiero hacer el cierre de caja al terminar mi turno, para verificar que el dinero en efectivo coincida con lo registrado.

**Criterios de aceptación:**
- [ ] Al abrir el turno se ingresa el monto inicial de efectivo.
- [ ] Al cerrar, el sistema muestra el total cobrado por medio de pago y el efectivo esperado.
- [ ] El manager ingresa el efectivo contado; si hay diferencia, queda registrada y se notifica al administrador.
- [ ] Un turno cerrado no puede modificarse; solo el administrador puede hacer correcciones con motivo.

**HU-15: Anular o corregir un cobro**
> Como **manager**, quiero anular un cobro cargado por error, para corregir la caja.

**Criterios de aceptación:**
- [ ] La anulación requiere un motivo obligatorio.
- [ ] La anulación no borra el registro: queda marcado como "Anulado" con fecha y usuario.
- [ ] La anulación revierte la extensión de membresía asociada, si corresponde.
- [ ] Solo se puede anular dentro del mismo turno; después, lo hace el administrador.

---

### É5. Registro de asistencias

**HU-16: Ver mis asistencias**
> Como **socio**, quiero ver cuándo fui al gimnasio y a qué hora entré y salí, para llevar un registro de mis entrenamientos.

**Criterios de aceptación:**
- [ ] Se muestra la lista de asistencias con fecha, hora de entrada y hora de salida.
- [ ] Se puede filtrar por semana y por mes.
- [ ] Se muestra la cantidad total de visitas en el período.

**HU-17: Registro automático de asistencia**
> Como **administrador**, quiero que cada ingreso quede registrado automáticamente con fecha, hora y forma de acceso (facial o manual), para tener un historial confiable.

**Criterios de aceptación:**
- [ ] Cada registro guarda: socio, fecha, hora exacta, tipo (entrada/salida), método (facial/manual) y puerta/cámara.
- [ ] Los registros no se pueden editar ni borrar desde la app.

---

### É6. Administración de usuarios manager

**HU-18: Crear usuario manager**
> Como **administrador**, quiero crear cuentas de manager, para que el personal pueda controlar el ingreso y la caja.

**Criterios de aceptación:**
- [ ] El administrador ingresa nombre, email, DNI y rol.
- [ ] Se envía una invitación por email para que el manager defina su contraseña.
- [ ] El manager creado solo tiene los permisos de su rol (ver sección 2).

**HU-19: Desactivar o modificar manager**
> Como **administrador**, quiero desactivar o cambiar los permisos de un manager, para revocar accesos cuando sea necesario.

**Criterios de aceptación:**
- [ ] Un manager desactivado no puede iniciar sesión ni operar la caja.
- [ ] Las acciones históricas del manager se conservan con su nombre.

---

### É7. Estadísticas e informes financieros

**HU-20: Dashboard de estadísticas**
> Como **administrador**, quiero ver estadísticas generales del gimnasio, para tomar decisiones con datos.

**Criterios de aceptación:**
- [ ] Se muestran: socios activos, nuevos socios del mes, bajas, socios por vencer.
- [ ] Se muestra la asistencia por día, por franja horaria y por día de la semana (horas pico).
- [ ] Se muestra la distribución de socios por plan.
- [ ] Los datos se pueden filtrar por rango de fechas.

**HU-21: Informe de ingresos**
> Como **administrador**, quiero ver los ingresos del gimnasio por período, medio de pago y manager, para conocer la facturación real.

**Criterios de aceptación:**
- [ ] Se muestran ingresos por día, semana y mes.
- [ ] Se desglosan por medio de pago (Mercado Pago, efectivo, tarjeta, transferencia).
- [ ] Se desglosan por manager (cobros cargados en caja).
- [ ] Se incluyen cobros anulados como ítem separado.

**HU-22: Informe de gastos y resultado**
> Como **administrador**, quiero ver el resultado neto (ingresos menos gastos) del período, para saber si el gimnasio es rentable.

**Criterios de aceptación:**
- [ ] Se muestra: total ingresos, total gastos y resultado neto por período.
- [ ] Se puede comparar un mes con el anterior.

**HU-23: Exportar informes**
> Como **administrador**, quiero exportar los informes a Excel o PDF, para compartirlos con mi contador.

**Criterios de aceptación:**
- [ ] Los informes de ingresos, gastos y asistencias se exportan a PDF y Excel.
- [ ] La exportación respeta el rango de fechas seleccionado.

---

### É8. Gastos del gimnasio

**HU-24: Registrar gasto**
> Como **administrador**, quiero registrar los gastos del gimnasio (alquiler, servicios, sueldos, mantenimiento, etc.), para tener el control de costos.

**Criterios de aceptación:**
- [ ] Campos: fecha, categoría, descripción, monto, proveedor y medio de pago.
- [ ] Se puede adjuntar una foto o PDF de la factura.
- [ ] Las categorías son administrables.

**HU-25: Gastos recurrentes**
> Como **administrador**, quiero cargar gastos que se repiten todos los meses, para no tener que registrarlos a mano cada vez.

**Criterios de aceptación:**
- [ ] Se puede definir un gasto mensual con monto y día de vencimiento.
- [ ] El sistema avisa cuando un gasto recurrente no fue cargado en el mes.

---

### É9. Seguridad, privacidad y datos biométricos

**HU-26: Consentimiento para datos biométricos**
> Como **socio**, quiero saber qué datos se guardan de mi rostro y poder dar o retirar mi consentimiento, para decidir sobre el uso de mi información.

**Criterios de aceptación:**
- [ ] Antes de tomar fotos, se muestra un texto claro sobre qué se guarda, para qué y por cuánto tiempo.
- [ ] El consentimiento queda registrado con fecha y versión del texto.
- [ ] El socio puede retirar el consentimiento; al hacerlo, sus plantillas faciales se eliminan y debe usar el ingreso manual.

**HU-27: Protección de datos**
> Como **administrador**, quiero que las fotos y las plantillas faciales estén cifradas y con acceso restringido, para cumplir con la normativa de protección de datos.

**Criterios de aceptación:**
- [ ] Las imágenes y las plantillas faciales se guardan cifradas en reposo y en tránsito (TLS).
- [ ] Solo el sistema de reconocimiento accede a las plantillas; los managers no pueden descargarlas.
- [ ] Se registra un log de accesos a datos personales.

**HU-28: Eliminación de cuenta y datos**
> Como **socio**, quiero solicitar la eliminación de mi cuenta y mis datos, para ejercer mi derecho de privacidad.

**Criterios de aceptación:**
- [ ] La solicitud se puede hacer desde la app.
- [ ] Se eliminan fotos y plantillas faciales; los registros contables se conservan anonimizados según la ley vigente.

**HU-29: Roles y autenticación segura**
> Como **administrador**, quiero que cada usuario tenga permisos según su rol y que el acceso al panel sea seguro, para proteger la información.

**Criterios de aceptación:**
- [ ] Se aplica control de acceso por rol en todas las pantallas y endpoints.
- [ ] El administrador puede activar autenticación en dos pasos (2FA).
- [ ] Las sesiones expiran por inactividad.

---

## 5. Reglas de negocio

1. **Período mensual:** una membresía dura un mes calendario desde su fecha de inicio o desde el vencimiento anterior si el socio renueva antes de vencer.
2. **Renovación anticipada:** si el socio paga antes del vencimiento, los días restantes se suman al nuevo período.
3. **Ingreso:** solo con membresía activa (o dentro del período de gracia configurado).
4. **Acceso facial:** requiere socio con consentimiento vigente y al menos una plantilla facial válida.
5. **Pagos en efectivo:** se registran solo desde el turno de caja de un manager.
6. **Registros inmutables:** asistencias, pagos y movimientos de caja no se borran; se anulan con motivo.
7. **Zona horaria:** todas las fechas y horas se guardan en UTC y se muestran en la hora local del gimnasio.

---

## 6. Requisitos no funcionales

- **Plataforma:** aplicación móvil (socios) y panel web (manager y administrador).
- **Disponibilidad:** el control de acceso debe funcionar aunque se corte internet (modo offline con sincronización posterior).
- **Rendimiento:** reconocimiento facial en menos de 3 segundos.
- **Precisión:** umbral de coincidencia configurable; se debe medir la tasa de falsos positivos antes de producción.
- **Integraciones:** API de Mercado Pago (Checkout Pro, suscripciones y webhooks), servicio de email y lector/cámara de la puerta.
- **Auditoría:** todas las acciones de manager y administrador quedan registradas con usuario, fecha y hora.
- **Respaldo:** copia de seguridad diaria de la base de datos.

---

## 7. Preguntas abiertas

1. ¿Cuántas sedes o puertas de acceso tiene el gimnasio?
2. ¿Qué hardware de cámara o torniquete se usará para el reconocimiento facial?
3. ¿Se necesita facturación electrónica (AFIP/ARCA) para los cobros?
4. ¿Los planes incluyen clases o solo acceso al gimnasio?
5. ¿El período de gracia por defecto de 3 días es correcto?
6. ¿Los socios podrán reservar clases o turnos en la app? (no incluido en esta versión)

---

## 8. Fuera de alcance (versión 1.0)

- Reserva de clases y turnos.
- Venta de productos (suplementos, indumentaria) en el punto de venta.
- Rutinas de entrenamiento personalizadas.
- Facturación electrónica automática.
- Reconocimiento facial biométrico y control automático de acceso: fuera de alcance de la v1.0; el ingreso se registra de forma manual por el manager.
