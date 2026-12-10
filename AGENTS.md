# AGENTS.md

## Proyecto
<!-- 1–2 líneas: qué es y para quién -->
Este proyecto consta de un encargo el cual consiste en crear una aplicación y desplegarla en un entorno de AWS Academy.

### Contexto

Un cliente arma un carrito y confirma una venta. El sistema registra la solicitud como PENDING, la procesa en dos etapas
Kafka y la marca PROCESSED solo después de guardar el resultado final. El frontend de consulta obtiene sus datos desde
el BFF/CRUD y no lee los topics ni presenta registros PENDING o REJECTED como ventas procesadas.

## Mapa
<!-- Solo lo no obvio: puntos de entrada, módulos clave. Detalle en docs/ -->

## Stack
<!-- tecnología: propósito -->
- terraform: para el despliegue de infraestructura (IaC) en AWS Academy.
- Apache Kafka: para el proceso de información.
- Spring Boot: Para la creación de microservicios y BFF.
- Microsoft Entra ID: para la autenticación y autorización de los usuarios.


## Comandos
- Dev / build / lint:
- Test de un archivo:
- Suite completa:

## Skills del proyecto
<!-- Lista opcional de skills locales (ej. en .agents/skills/ o skills/) y cuándo activarlas -->
- Si el repositorio contiene skills locales o configuradas, consulta su descripción antes de iniciar tareas especializadas y cárgalas/aplícalas solo cuando coincidan con la intención de la tarea.
- Al delegar a un subagente, indícale explícitamente qué skill debe seguir (o pásale sus instrucciones clave) si la subtarea lo requiere.

## Flujo de trabajo
- Ejecuta tú directamente las tareas acotadas (1–2 archivos, causa conocida), con su test.
- Usa subagentes solo para: (a) exploración con mucha lectura, (b) tareas independientes en paralelo, (c) revisión con contexto limpio. Planificar y decidir se queda en el agente principal.
- Los subagentes no crean subagentes. Reciben objetivo, archivos relevantes, skills aplicables y criterio de "hecho"; devuelven ≤15 líneas: conclusión, rutas `archivo:línea` y riesgos. Sin volcar código ni logs.
- Lee con precisión: grep o rangos antes que archivos completos; no releas lo que ya está en contexto.
- Si Engram está disponible: consúltalo antes de explorar y guarda solo decisiones, contratos y estado de tareas largas.

## Tareas grandes (≥3 fases)
- Antes de ejecutar, presenta un plan breve: fases, dependencias y qué es paralelizable.
- Pregunta una sola vez el modo: **secuencial**, **paralelo** (solo fases independientes) o **mixto** (recomendado por ti). Indica en una línea el costo/riesgo de cada uno.
- Si el usuario ya indicó el modo en su solicitud, no preguntes.
- Paralelo solo si las fases no tocan los mismos archivos; si hay solape, fuerza secuencial en ese tramo.
- Máximo 3–4 subagentes simultáneos.
- Al cerrar cada fase, resume en ≤10 líneas y continúa; detente si falla (regla de 2 reintentos).

## Convenciones
- Responde en español; código, commits e identificadores en inglés.
- Tras implementar, ejecuta solo los tests afectados (límite máx. 5 min / 300s) e indica el comando de la suite completa.
- Si el mismo intento falla 2 veces seguidas: detente, resume causa e hipótesis, y pide intervención. No repitas el enfoque.
- Respeta tipado, linters y formato del repo.

## Restricciones
- Pide confirmación antes de: `git push`, `git reset --hard`, borrados masivos, migraciones o cambios en BD no local, e instalar dependencias.
- Nunca imprimas en consola/chat ni commitees `.env` o credenciales. Pide confirmación antes de leer o editar un `.env` local; exige doble confirmación si es de staging o producción.

## Estrategia de branching

Se utilizará una estrategia de Trunk Based Development, por lo que existira una rama llamada main mientras que para nuevas funcionalidades se crearan ramas segun las conveciones especificadas en CONTRIBUTING.md. se utiliza este enfoque para despliegues mas rapidos y frecuentes.

Al realizar commits push o pr seguir los estandares de CONTRIBUTING.md, CODE_OF_CONDUCT.md y CHANGELOG.md para un mejor estandar
