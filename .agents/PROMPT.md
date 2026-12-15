Se necesita implementar la siguiente infraestructura:

Un cluster de EKS para AWS Academy y que pueda destruirse por completo con terraform. debe tener 2 nodos (ademas del nodo maestro). Un nodo contendra los microservicios de `Administrador` y `Venta`, mientras que en el otro nodo estarán `SaleProcessor` y `SaleValidator`.

Estos microservicios deberan realizar transacciones a PostgreSQL

- El MS CRUD mantiene catálogo, consulta ventas y persiste estados. Al aceptar una venta, crea registro PENDING y un evento Outbox en una transacción PostgreSQL; un publicador emite el evento a ventas-raw para evitar la doble escritura DB/Kafka.
- El MS CRUD consume ventas-procesadas y ventas-rechazadas, actualiza el estado y guarda el resultado/correlación en PostgreSQL. La consulta del panel filtra explícitamente status=PROCESSED.

Por lo que se debera crear un RDS PostgreSQL con su grupo de seguridad llamado rds-sg.

Para el frontend que estará en un s3 llamado: `et-cloud-native-frontend` este se conectará al backend mediante una API Gateway que para validar las peticiones tendra un `JWT Authorizer` (No es una lambda). Este Api Gateway validará la petición y por medio de un `ALB` llegará al microservicio que corresponde.

