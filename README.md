# ET_CLOUD_NATIVE
Examen transversal de cloudnative

## Tareas 

son tareas por el momento.

### Andres

Encargado de realizar el BFF y el Microservicio que consumira tanto el front como apache kafka

- El BFF entrega un contrato adecuado a las vistas, coordina llamadas y aplica autorización contextual; no concentra la lógica de procesamiento de ventas.

-  El MS CRUD mantiene catálogo, consulta ventas y persiste estados. Al aceptar una venta, crea    registro PENDING y un evento Outbox en una transacción PostgreSQL; un publicador emite el evento a ventas-raw para evitar la doble escritura DB/Kafka.

- El MS CRUD consume ventas-procesadas y ventas-rechazadas, actualiza el estado y guarda el resultado/correlación en PostgreSQL. La consulta del panel filtra explícitamente status=PROCESSED.

- Crear un docker-compose.yml que tenga los backend y una base de datos postgresql para simular el desarrollo en local

Solo integrar el backend. no incluir apache kafka

- ambos microservicios deben ser con springboot. pero el BFF puede estar hecho en cualquier lenguaje

### Gonzalo

Encargado de realizar el frontend de la aplicación

- Implementar dos aplicaciones o una aplicación con dos vistas: carrito de compras con catálogo y checkout; panel de ventas procesadas.

- Autenticar usuarios con Microsoft Entra ID mediante OpenID Connect y OAuth 2.0 Authorization Code con PKCE.

- utilizar react.