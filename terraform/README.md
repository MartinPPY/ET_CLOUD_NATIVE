# Infraestructura (Terraform, AWS Academy)

## Qué crea

VPC `10.0.0.0/16` en `us-east-1` con dos zonas de disponibilidad:

| Subred    | AZ         | CIDR           | Ruta por defecto |
|-----------|------------|----------------|------------------|
| public-a  | us-east-1a | `10.0.0.0/24`  | Internet Gateway |
| public-b  | us-east-1b | `10.0.1.0/24`  | Internet Gateway |
| private-a | us-east-1a | `10.0.10.0/24` | NAT Gateway      |
| private-b | us-east-1b | `10.0.11.0/24` | NAT Gateway      |

Hay un solo NAT Gateway, en la subred pública de `us-east-1a`.

**RDS:** PostgreSQL 16 (la misma versión que `backend/docker-compose.yml`), `db.t3.micro`, sin acceso público, base
`sales_db` y usuario `sales_user`.

**EC2** (Debian 13, `t3.medium`), con Docker, Docker Compose, Nginx y agente SSM instalados al arrancar:

| Instancia      | Subred    | IP pública | Grupo de seguridad |
|----------------|-----------|------------|--------------------|
| ec2-zookeeper  | public-a  | Sí (+ EIP opcional) | sg-zookeeper, sg-kafka-ui |
| ec2-broker-1   | private-a | No         | sg-kafka           |
| ec2-broker-2   | private-b | No         | sg-kafka           |
| ec2-monitoring | public-a  | Sí (+ EIP opcional) | sg-monitoring |
| ec2-frontend   | public-a  | Sí (+ EIP opcional) | sg-frontend |

Las instancias se crean solo después del NAT Gateway, porque descargan los paquetes a través de él. Kafka, ZooKeeper y
las herramientas de monitoreo todavía no se instalan.

**Por qué cada componente está en esa subred**

- **Subred pública (`public-a`)**, solo lo que necesita una Elastic IP y un DNS público:
  - `ec2-frontend`.
  - `ec2-monitoring` (Grafana).
  - `ec2-zookeeper` (Kafka UI en `kafka.martin-romero.cl`).
  - ZooKeeper comparte ese host, pero `sg-zookeeper` solo acepta el 2181 desde los brokers (`sg-kafka`), así que no es
    alcanzable desde internet.
- **Subredes privadas**, todo lo que guarda o mueve datos:
  - Los dos brokers, uno por AZ (`ec2-broker-1` en `private-a` y `ec2-broker-2` en `private-b`). Así, una caída de AZ
    deja una réplica viva (RF=2, `min.insync.replicas=1`).
  - RDS, los nodos EKS y el ALB interno.
  - Salen a internet solo por el NAT Gateway (paquetes, imágenes y SSM).
- **Administración:** ninguna instancia abre el puerto 22; todo se hace por SSM (`LabInstanceProfile`).

**Grupos de seguridad**

| Grupo         | Entrada permitida                  |
|---------------|------------------------------------|
| sg-kafka      | sg-kafka (replicación entre brokers), sg-monitoring, `kafka_broker_port` (9092) desde sg-zookeeper (Kafka UI / kafka-init) y desde el cluster EKS |
| sg-zookeeper  | TCP 2181 solo desde sg-kafka; 9405, 9100 y 12345 solo desde sg-monitoring |
| sg-kafka-ui   | TCP 80 (HTTP) y TCP 443 (HTTPS) desde internet (`0.0.0.0/0`), solo en `ec2-zookeeper` |
| sg-monitoring | TCP 80/443 desde internet (`0.0.0.0/0`) y `monitoring_ingress_ports` (3100, 4317, 4318, 9090) desde `sg-kafka`, `sg-zookeeper` y EKS |
| sg-frontend   | TCP 80 (HTTP) y TCP 443 (HTTPS) desde internet (`0.0.0.0/0`) |
| sg-rds        | puerto 5432 desde las subredes privadas y desde el cluster EKS |
| sg-alb        | puerto 80 solo desde el VPC Link de API Gateway |
| cluster EKS   | `bff_node_port` (30080) solo desde sg-alb |

AWS no permite nombres de grupo que empiecen con `sg-`: el nombre real es `kafka-sg`, `zookeeper-sg`, `kafka-ui-sg`, `monitoring-sg`, `frontend-sg`, `rds-sg` y
`alb-sg`, y el tag `Name` lleva `sg-kafka`, `sg-zookeeper`, `sg-kafka-ui`, `sg-monitoring`, `sg-frontend`, `sg-rds` y `sg-alb`.

**EKS** (`et-sales-eks`, sin Auto Mode) con el control plane administrado por AWS y 2 nodos `t3.medium`, uno por
node group. Cada grupo puede crecer hasta `eks_node_group_max_size` nodos (2 por defecto) para la demo de scale-out
(`DEPLOY_EKS.md` §7.1). Terraform ignora los cambios de `desired_size` hechos con la CLI.

| Node group | Label `workload` | Subred    | Microservicios                 |
|------------|------------------|-----------|--------------------------------|
| api        | `api`            | private-a | Administrador (BFF) y Venta    |
| processing | `processing`     | private-b | SaleValidator y SaleProcessor  |

Para que `terraform destroy` lo borre todo, Auto Mode está deshabilitado (`compute_config`, `elastic_load_balancing`
y `block_storage` en `false`), los add-ons `vpc-cni`, `kube-proxy` y `coredns` son `aws_eks_addon`, y no se usa AWS
Load Balancer Controller: el ALB lo crea Terraform. El cluster y los nodos usan `LabRole` (Academy no permite crear
roles).

**ECR:** repositorios `et-sales/administrador`, `et-sales/venta`, `et-sales/sale-validator` y
`et-sales/sale-processor` (`force_delete`).

**Entrada pública**

- **API Gateway** (HTTP API) con **JWT Authorizer** de Entra ID (issuer `https://login.microsoftonline.com/<tenant>/v2.0`,
  audience = client ID de la API). Ruta `ANY /{proxy+}` → BFF con JWT. CORS solo para `frontend_url` (+ `extra_cors_origins`).
- **VPC Link** → **ALB interno**: acción por defecto al NodePort del BFF en el nodo `api` (y bloqueo `403` a `/actuator/prometheus`). Si Academy bloquea el VPC Link, `-var alb_internal=false`
  publica el ALB y API Gateway lo llama por internet.
- **Frontend:** instancia `ec2-frontend` en `public-a` con `sg-frontend` (solo HTTP/HTTPS) y Nginx instalado. Permite
  asociar una Elastic IP ya creada (`frontend_eip`) y configurar la URL pública (`frontend_url`) en `terraform.tfvars`;
  el navegador consume los microservicios a través del `api_endpoint` de API Gateway.
- **Kafka UI (`ec2-zookeeper`):** instancia en `public-a` con `sg-kafka` (tráfico interno de Kafka/ZooKeeper/JMX) + `sg-kafka-ui`
  (HTTP/HTTPS público para Nginx/Certbot). Permite asociar una Elastic IP ya creada (`zookeeper_eip`) y configurar la URL pública
  (`zookeeper_url`) en `terraform.tfvars`; el acceso a Kafka UI usa usuario y contraseña locales (`LOGIN_FORM`) sin pasar por API Gateway ni ALB.
- **Observabilidad (`ec2-monitoring`):** instancia en `public-a` con `sg-monitoring` (HTTP/HTTPS público + puertos de
  telemetría internos desde Kafka y EKS) y Nginx instalado. Permite asociar una Elastic IP ya creada (`monitoring_eip`)
  y configurar la URL pública (`monitoring_url`) en `terraform.tfvars`, manteniendo su IP privada (`monitoring_private_ip`)
  para recibir métricas y logs dentro de la VPC; el acceso a Grafana usa usuario y contraseña locales sin pasar por API Gateway ni ALB.

El despliegue de imágenes, manifiestos y frontend está en [`DEPLOY_EKS.md`](../DEPLOY_EKS.md).

## Requisitos

- Terraform 1.14 o superior y AWS CLI.
- Laboratorio de AWS Academy Learner Lab iniciado. Copia las credenciales de **AWS Details > AWS CLI** en
  `~/.aws/credentials`. Son temporales: hay que renovarlas en cada sesión. No las guardes en el repositorio.
- Para entrar a las instancias, el
  [plugin de Session Manager](https://docs.aws.amazon.com/systems-manager/latest/userguide/session-manager-working-with-install-plugin.html).

## Uso

La contraseña de la base de datos no tiene valor por defecto. Defínela en la terminal antes de `plan`, `apply` o
`destroy` (mínimo 8 caracteres, sin `/`, `"`, `@` ni espacios):

```powershell
$env:TF_VAR_db_password = Read-Host "Contraseña de la base de datos" -MaskInput
```

También son obligatorios el tenant de Entra ID y el client ID de la app registration de la API (JWT Authorizer):

```powershell
$env:TF_VAR_entra_tenant_id = "<tenant-id>"; $env:TF_VAR_entra_api_client_id = "<api-client-id>"
```

Desde esta carpeta:

```powershell
terraform init
```

```powershell
terraform plan
```

```powershell
terraform apply
```

El NAT Gateway, el RDS, las EC2, el cluster EKS, sus nodos y el ALB cobran por hora mientras existen. Al terminar de trabajar:

```powershell
terraform destroy
```

`destroy` borra la base de datos sin snapshot final.

## Comprobar las instancias

El arranque tarda unos minutos. Las cuatro deben aparecer como `Online`:

```powershell
aws ssm describe-instance-information --query "InstanceInformationList[].[InstanceId,PingStatus]" --output table
```

Abre una sesión (el ID sale de `terraform output ec2_instances`):

```powershell
aws ssm start-session --target <instance-id>
```

Dentro de la sesión, `sudo docker --version`, `sudo docker compose version` y `nginx -v` deben responder. Si no, revisa
`/var/log/cloud-init-output.log`.

## Validación

No requiere credenciales (las pruebas usan un provider simulado):

```powershell
terraform fmt -check -recursive
```

```powershell
terraform validate
```

```powershell
terraform test
```

El estado (`terraform.tfstate`) es local y no se versiona: contiene la contraseña de la base de datos.
`.terraform.lock.hcl` sí se versiona.
