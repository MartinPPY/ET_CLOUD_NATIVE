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

**EC2** (Debian 13, `t3.medium`, sin IP pública), con Docker, Docker Compose y agente SSM instalados al arrancar:

| Instancia      | Subred    | Grupo de seguridad |
|----------------|-----------|--------------------|
| ec2-zookeeper  | private-a | sg-kafka           |
| ec2-broker-2   | private-b | sg-kafka           |
| ec2-monitoring | private-a | sg-monitoring      |

Las instancias se crean solo después del NAT Gateway, porque descargan los paquetes a través de él. Kafka, ZooKeeper y
las herramientas de monitoreo todavía no se instalan.

**Grupos de seguridad**

| Grupo         | Entrada permitida                  |
|---------------|------------------------------------|
| sg-kafka      | sg-kafka y sg-monitoring           |
| sg-monitoring | sg-kafka solo por TCP 3100, 4317, 4318 y 9090 (`monitoring_ingress_ports`) |
| sg-rds        | puerto 5432 desde las subredes privadas y desde el cluster EKS |
| sg-kafka (+)  | `kafka_broker_port` (9092) desde el cluster EKS; `kafka_ui_port` (8080) solo desde sg-alb |
| sg-alb        | puerto 80 solo desde el VPC Link de API Gateway |
| cluster EKS   | `bff_node_port` (30080) solo desde sg-alb |

AWS no permite nombres de grupo que empiecen con `sg-`: el nombre real es `kafka-sg`, `monitoring-sg`, `rds-sg` y
`alb-sg`, y el tag `Name` lleva `sg-kafka`, `sg-monitoring`, `sg-rds` y `sg-alb`.

**EKS** (`et-sales-eks`, sin Auto Mode) con el control plane administrado por AWS y 2 nodos `t3.medium`, uno por
node group:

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
  audience = client ID de la API). Ruta `ANY /{proxy+}` → BFF con JWT; rutas `/kafka-ui` sin JWT (Kafka UI hace su
  propio login con Entra ID). CORS solo para la URL de CloudFront (+ `extra_cors_origins`).
- **VPC Link** → **ALB interno**: acción por defecto al NodePort del BFF en el nodo `api`; `/kafka-ui*` a
  `ec2-zookeeper:8080`. Si Academy bloquea el VPC Link, `-var alb_internal=false` publica el ALB y API Gateway lo
  llama por internet.
- **Frontend:** bucket privado `et-cloud-native-frontend` servido por **CloudFront** con OAC (HTTPS, requisito de las
  redirect URI de Entra ID).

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

El arranque tarda unos minutos. Las tres deben aparecer como `Online`:

```powershell
aws ssm describe-instance-information --query "InstanceInformationList[].[InstanceId,PingStatus]" --output table
```

Abre una sesión (el ID sale de `terraform output ec2_instances`):

```powershell
aws ssm start-session --target <instance-id>
```

Dentro de la sesión, `sudo docker --version` y `sudo docker compose version` deben responder. Si no, revisa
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
