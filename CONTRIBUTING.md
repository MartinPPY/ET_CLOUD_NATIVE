# Guía de contribución

Gracias por contribuir. Este proyecto consiste en una aplicación de ventas desplegada en AWS Academy: un cliente arma un
carrito y confirma una venta; el sistema la registra como `PENDING`, la procesa en dos etapas Kafka y la marca
`PROCESSED` solo después de guardar el resultado final. El frontend de consulta lee desde el BFF/CRUD, nunca desde los
topics, y no muestra registros `PENDING` o `REJECTED` como ventas procesadas.

**Stack:** Terraform (IaC en AWS Academy), Apache Kafka, Spring Boot (microservicios y BFF) y Microsoft Entra ID
(autenticación y autorización).

Al participar aceptas cumplir el [Código de Conducta](CODE_OF_CONDUCT.md).

## Idioma

- Documentación y comunicación (issues, PR, revisiones): español.
- Código, identificadores, mensajes de commit y nombres de rama: inglés.

## Estrategia de branching: Trunk Based Development

- La única rama de larga vida es `main`. Siempre debe estar en estado desplegable.
- Todo cambio nuevo se hace en una rama corta creada desde `main` y se integra de vuelta mediante Pull Request.
- Las ramas viven pocas horas o días (idealmente menos de 2 días). Si un cambio es grande, divídelo en PR pequeños.
- No se hacen commits directos a `main`.
- Se prefiere integrar con **squash merge** para mantener un historial lineal, con un commit por PR.
- Las funcionalidades incompletas se ocultan tras una bandera de configuración en lugar de mantener ramas largas.

### Nombres de rama

Formato: `<tipo>/<descripcion-corta-en-kebab-case>`; opcionalmente con el ID de la tarea: `<tipo>/<id>-<descripcion>`.

| Tipo       | Uso                                              | Ejemplo                          |
|------------|--------------------------------------------------|----------------------------------|
| `feat`     | Nueva funcionalidad                              | `feat/sale-processing-stage-two` |
| `fix`      | Corrección de un error                           | `fix/rejected-sales-in-bff`      |
| `docs`     | Solo documentación                               | `docs/contributing-guide`        |
| `chore`    | Mantenimiento, dependencias, configuración       | `chore/update-spring-boot`       |
| `refactor` | Cambio interno sin alterar comportamiento        | `refactor/sale-status-mapper`    |
| `test`     | Agregar o corregir pruebas                       | `test/kafka-consumer-retries`    |
| `ci`       | Pipelines y automatización                       | `ci/terraform-validate`          |
| `infra`    | Terraform / infraestructura en AWS Academy       | `infra/msk-topics`               |
| `hotfix`   | Corrección urgente sobre lo desplegado           | `hotfix/entra-token-validation`  |

## Commits

Se sigue [Conventional Commits](https://www.conventionalcommits.org/) con el mensaje en **inglés**:

```
<tipo>(<alcance opcional>): <descripción en imperativo, minúscula, sin punto final>

<cuerpo opcional: qué y por qué>

<pie opcional: BREAKING CHANGE, referencias a issues>
```

- Tipos: `feat`, `fix`, `docs`, `style`, `refactor`, `perf`, `test`, `build`, `ci`, `chore`, `revert`.
- Alcances sugeridos: `bff`, `crud`, `kafka`, `auth`, `frontend`, `infra`, `docs`.
- Primera línea de 72 caracteres como máximo.
- Un commit = un cambio lógico. Un cambio incompatible se marca con `!` (`feat(kafka)!: ...`) o con `BREAKING CHANGE:` en el pie.

Ejemplos:

```
feat(kafka): add second processing stage consumer
fix(bff): exclude PENDING and REJECTED sales from the query endpoint
infra: provision kafka topics with terraform
docs: add contributing guide
```

## Pull Requests

1. Parte de un `main` actualizado y crea tu rama según las convenciones anteriores.
2. Mantén el PR pequeño y enfocado en un solo objetivo.
3. Verifica localmente lo que aplique antes de abrirlo:
   - Build y tests afectados del servicio modificado (suite completa si el cambio es transversal).
   - `terraform fmt` y `terraform validate` si tocaste infraestructura.
4. Actualiza [CHANGELOG.md](CHANGELOG.md) en la sección `Unreleased` si el cambio es visible para usuarios u operación.
5. Abre el PR contra `main` con título en formato Conventional Commits y una descripción que incluya:
   - **Qué** cambia y **por qué**.
   - **Cómo se probó**.
   - Impacto en contratos (eventos Kafka, API del BFF/CRUD), infraestructura o configuración.
6. Requiere al menos una aprobación y pipeline en verde antes de integrar.
7. Resuelve los comentarios de revisión con nuevos commits; el squash final deja el historial limpio.

### Criterios de aceptación específicos

- El estado `PROCESSED` solo se asigna **después** de persistir el resultado final del procesamiento.
- El frontend y el BFF/CRUD no deben exponer registros `PENDING` ni `REJECTED` como ventas procesadas.
- El frontend no consume topics de Kafka directamente; solo el BFF/CRUD.
- Los cambios de contrato en eventos Kafka deben ser compatibles hacia atrás o estar claramente marcados como `BREAKING CHANGE`.

## Seguridad y secretos

- Nunca commitees `.env`, credenciales de AWS Academy, secretos de Entra ID ni tokens. Verifica que estén en `.gitignore`.
- No imprimas credenciales en logs, issues ni PR.
- Las credenciales de AWS Academy son temporales; no las dejes en código ni en el estado de Terraform versionado.
- Si expones un secreto por accidente, avisa a los mantenedores de inmediato y rótalo; borrarlo del último commit no es suficiente.

## Estilo de código

- Respeta el formato, tipado y linters definidos en el repositorio.
- Java/Spring Boot: nombres de paquetes y clases en inglés, sin lógica de negocio en controladores.
- Terraform: ejecuta `terraform fmt` y nombra los recursos de forma consistente y descriptiva.
- Añade o actualiza pruebas junto con el código que modificas.

## Reporte de problemas

Abre un issue indicando: contexto, pasos para reproducir, resultado esperado vs. obtenido y, si aplica, logs
**sin información sensible**. Para conductas inapropiadas sigue el [Código de Conducta](CODE_OF_CONDUCT.md).
