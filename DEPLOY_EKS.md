# Despliegue en EKS (AWS Academy)

Guía paso a paso para levantar la infraestructura con Terraform, configurar las instancias EC2 mediante los scripts de
Node.js (`scripts/`), publicar las imágenes en ECR y desplegar los microservicios y agentes de observabilidad en EKS.

Los comandos son directos (sin variables de shell ni bucles): reemplaza los valores entre `<...>` por los que te
entregue `terraform output`.

```
Navegador ─HTTPS─► ec2-frontend (Nginx + Certbot :443 ─► contenedor :8080)
    │
    ├─► API Gateway (HTTP API, JWT Authorizer Entra ID) ─► VPC Link ─► ALB interno
    │       └─ /* ─► NodePort 30080 ─► nodo "api":        Administrador (BFF) ─► Venta ─► RDS PostgreSQL
    │                                  nodo "processing": SaleValidator + SaleProcessor ◄─► Kafka (EC2)
    ├─HTTPS (User/Pass)─► ec2-zookeeper  (kafka.martin-romero.cl,      EIP + Nginx :443 ─► Kafka UI :8080)
    └─HTTPS (User/Pass)─► ec2-monitoring (monitoring.martin-romero.cl, EIP + Nginx :443 ─► Grafana  :3000)
```

## 0. Requisitos

- AWS CLI v2 (con el plugin de Session Manager), Terraform ≥ 1.14, kubectl, Docker, Node.js ≥ 22.4 (para los scripts de
  despliegue de EC2 y generación de dashboards de Grafana) y `tar` en el `PATH` (incluido en Windows 10+).
- Credenciales del Learner Lab cargadas (AWS Details → AWS CLI) en `~/.aws/credentials`. Caducan con la sesión.
- Un bucket S3 temporal en `us-east-1` (por defecto `actividad-devops`, configurable en `scripts/.env`) usado por los
  scripts de despliegue para transferir el paquete y los `.env` a las EC2 (el prefijo de cada ejecución se elimina
  automáticamente al finalizar).
- Microsoft Entra ID:
  - App registration **API** (BFF): expone `Sales.Read` y `Sales.Write`; en su manifiesto
    `"accessTokenAcceptedVersion": 2` (el JWT Authorizer valida el issuer `.../v2.0`).
  - App registration **SPA** (frontend): redirect URIs `<frontend_url>/redirect.html` y `<frontend_url>/`.

## 1. Infraestructura con Terraform

Antes de ejecutar Terraform, crea el archivo `terraform/terraform.tfvars` (ignorado por git) con los valores requeridos:

```hcl
db_password         = "<tu-password-rds>"
entra_tenant_id     = "<tenant-id>"
entra_api_client_id = "<api-client-id>"
```

> Para producción, agrega también en `terraform/terraform.tfvars` las variables `frontend_url`
> (ej. `https://et.martin-romero.cl`), `frontend_eip`, `monitoring_url` (`https://monitoring.martin-romero.cl`),
> `monitoring_eip`, `zookeeper_url` (`https://kafka.martin-romero.cl`) y `zookeeper_eip`. Sin `frontend_url` ni
> `frontend_eip`, el CORS del API Gateway y el output `frontend_url` quedan en `http://localhost:5173`.

Entra al directorio de Terraform y crea la infraestructura:

```bash
cd terraform
terraform init
terraform plan -out tfplan
terraform apply tfplan
```

- `terraform init`: descarga el provider AWS y registra los módulos.
- `terraform plan -out tfplan`: muestra los recursos a crear (VPC, RDS, EC2 Kafka/monitoring/frontend, EKS, ECR, ALB y API Gateway) y guarda el plan.
- `terraform apply tfplan`: crea la infraestructura (EKS tarda ~15 min).

> Si `terraform apply` falla al crear el VPC Link (restricción de AWS Academy), aplica de nuevo con
> `terraform apply -var alb_internal=false`: el ALB pasa a público y API Gateway lo llama por internet.

Consulta los valores que necesitarás en los siguientes pasos y vuelve a la raíz del repositorio:

```bash
terraform output -raw ecr_registry
terraform output -raw eks_cluster_name
cd ..
```

Guarda a mano ambos resultados: los usarás como `<ecr-registry>` y `<cluster-name>`.

## 2. Configuración de las EC2 con scripts de Node.js

Las cinco instancias EC2 (`ec2-zookeeper`, `ec2-broker-1`, `ec2-broker-2`, `ec2-frontend` y `ec2-monitoring`) se configuran de forma
automatizada mediante el script en Node.js de [`scripts/`](scripts/README.md) usando S3 (URLs prefirmadas) y AWS SSM
Run Command, sin necesidad de abrir sesiones manuales ni clonar el repositorio en las instancias.

El script cubre los cuatro *targets*:

| Target | Instancias EC2 | Qué despliega |
|---|---|---|
| `monitoring` | `ec2-monitoring` | Prometheus, Loki y Grafana (`deploy/monitoring`) + Nginx/Certbot |
| `kafka` | `ec2-zookeeper`, `ec2-broker-1`, `ec2-broker-2` | ZooKeeper y Kafka UI (subred pública), Broker 1 y Broker 2 (`deploy/broker`, subredes privadas), JMX exporter y creación de los 6 topics (`kafka-init`) + Nginx/Certbot |
| `frontend` | `ec2-frontend` | Build y arranque de la SPA React en contenedor (`deploy/frontend`, con inyección de `VITE_*` en `/config.js`) + Nginx/Certbot |
| `agent` | `ec2-zookeeper`, `ec2-broker-1`, `ec2-broker-2`, `ec2-monitoring` | Grafana Alloy + node-exporter (`deploy/agent`), ejecutado al final tras `monitoring` |

1. Obtén la URL del API Gateway y las IPs públicas de las instancias expuestas para crear/verificar los registros DNS
   `A` (necesarios si despliegas con TLS activado):

```bash
terraform -chdir=terraform output -raw api_endpoint
terraform -chdir=terraform output -raw frontend_public_ip
terraform -chdir=terraform output -raw monitoring_public_ip
terraform -chdir=terraform output ec2_instances
```

2. Instala las dependencias del script y crea `scripts/.env` (ignorado por git) a partir de `scripts/.env.example`:

```bash
cd scripts
npm install
cp .env.example .env
```

Completa en `scripts/.env` el bucket (`S3_BUCKET`), `FRONTEND_URL`, las variables `VITE_*` (con `VITE_API_BASE_URL`
apuntando a `<api-url>`), las credenciales de Kafka UI y Grafana, y `CERTBOT_EMAIL`. Las credenciales AWS se toman de
`~/.aws/credentials` o variables `AWS_*`.

3. Valida la configuración y despliega todas las EC2 (`monitoring`, `kafka` y `frontend` corren en paralelo; `agent` va
   al final):

```bash
npm test
npm run deploy:dry-run
npm run deploy
cd ..
```

- **Sin TLS (HTTP)**: si aún no tienes los registros DNS `A` apuntando a las Elastic IP, usa `npm run deploy:http`
  (equivale a `npm run deploy -- --no-tls`). Nginx se instala en HTTP y Certbot se omite (si ya existía un certificado,
  se conserva).
- **Despliegue selectivo**: puedes ejecutar solo algunos *targets* pasando `--only` después de `--` (obligatorio con
  `npm run`; con `node main.js` no hace falta):

```bash
npm run deploy -- --only=kafka
npm run deploy -- --only=frontend
npm run deploy -- --only=monitoring,agent
```

> Al terminar (incluso si ocurre un error), el script elimina automáticamente el prefijo temporal `runs/<timestamp>/`
> del bucket S3. Para más detalles y estructura interna, consulta [`scripts/README.md`](scripts/README.md).

## 3. Conexión al cluster EKS

```bash
aws eks update-kubeconfig --region us-east-1 --name <cluster-name>
```

Agrega el cluster al kubeconfig local; quien ejecutó Terraform ya es administrador del cluster.

```bash
kubectl get nodes -L workload
```

Verifica los 2 nodos y su etiqueta `workload` (`api` y `processing`).

## 4. Imágenes en ECR

Autentica Docker contra el registro ECR de la cuenta:

```bash
aws ecr get-login-password --region us-east-1 | docker login --username AWS --password-stdin <ecr-registry>
```

Construye la imagen de cada microservicio etiquetada con su repositorio ECR:

```bash
docker build -t <ecr-registry>/et-sales/administrador:latest backend/Administrador
docker build -t <ecr-registry>/et-sales/venta:latest backend/Venta
docker build -t <ecr-registry>/et-sales/sale-validator:latest backend/SaleValidator
docker build -t <ecr-registry>/et-sales/sale-processor:latest backend/SaleProcessor
```

Sube las cuatro imágenes a ECR:

```bash
docker push <ecr-registry>/et-sales/administrador:latest
docker push <ecr-registry>/et-sales/venta:latest
docker push <ecr-registry>/et-sales/sale-validator:latest
docker push <ecr-registry>/et-sales/sale-processor:latest
```

## 5. Despliegue de los microservicios

1. Crea la configuración no secreta (ignorada por git) y complétala con los valores de `terraform output` (Kafka, RDS, Entra ID, CORS):

```bash
cp k8s/config.env.example k8s/config.env
```

2. Abre `k8s/kustomization.yaml` y reemplaza `ECR_REGISTRY` por tu `<ecr-registry>` en las 4 imágenes.

3. Crea el namespace `et-sales`:

```bash
kubectl apply -f k8s/namespace.yaml
```

4. Crea el Secret con las credenciales de RDS (puedes ver el usuario con `terraform -chdir=terraform output -raw db_username`):

```bash
kubectl create secret generic venta-db -n et-sales --from-literal=SPRING_DATASOURCE_USERNAME=<db-username> --from-literal=SPRING_DATASOURCE_PASSWORD=<db-password>
```

5. Aplica los manifiestos de Kubernetes:

```bash
kubectl apply -k k8s
```

6. Confirma que `administrador` y `venta` corren en el nodo `api`, y `sale-validator` y `sale-processor` en `processing`:

```bash
kubectl get pods -n et-sales -o wide
```

> Si más adelante publicas imágenes nuevas con la etiqueta `latest`, reinicia los deployments para que descarguen la nueva versión:
>
> ```bash
> kubectl rollout restart deployment -n et-sales
> ```

## 6. Agentes de observabilidad en EKS

El stack central de observabilidad (Prometheus, Loki y Grafana en `ec2-monitoring`) y los agentes de las EC2
(`deploy/agent` en `ec2-zookeeper`, `ec2-broker-1`, `ec2-broker-2` y `ec2-monitoring`) ya quedaron desplegados en el paso 2 mediante
`scripts/`. En EKS falta desplegar el DaemonSet de Alloy (`k8s/monitoring`), que envía métricas de kubelet/cAdvisor,
node-exporter, kube-state-metrics y los microservicios (`/actuator/prometheus`) por *remote write* hacia Prometheus, y
los logs de los pods hacia Loki. Grafana además consulta CloudWatch (RDS, ALB, API Gateway, NAT y EC2) con las
credenciales de `LabInstanceProfile`.

1. Obtén la IP privada de `ec2-monitoring` (destino de los agentes en EKS):

```bash
terraform -chdir=terraform output -raw monitoring_private_ip
```

2. Crea la configuración de los agentes de EKS y reemplaza `<EC2_MONITORING_PRIVATE_IP>` por la IP privada obtenida:

```bash
cp k8s/monitoring/config.env.example k8s/monitoring/config.env
```

3. Despliega Alloy, node-exporter (uno por nodo) y kube-state-metrics en el namespace `monitoring`, y revisa los pods:

```bash
kubectl apply -k k8s/monitoring
kubectl -n monitoring get pods -o wide
```

4. Abre Prometheus en `http://localhost:9090/targets` sin exponerlo mediante port-forwarding por SSM:

```bash
aws ssm start-session --target <ec2-monitoring-id> --document-name AWS-StartPortForwardingSession --parameters "portNumber=9090,localPortNumber=9090"
```

Los jobs `kafka-brokers`, `zookeeper`, `node-exporter` y `alloy-ec2` deben estar `UP`, y `up{job="kubernetes-pods"}`
debe devolver los 4 microservicios, node-exporter y kube-state-metrics.

Los dashboards se aprovisionan en la carpeta **ET Sales**: Resumen, Cluster EKS, Microservicios, Kafka y ZooKeeper,
Infraestructura EC2, Servicios AWS (CloudWatch) y Logs. Se generan con
`node deploy/monitoring/grafana/generate-dashboards.js deploy/monitoring/grafana/provisioning/dashboards`; si los editas en la UI,
lleva el cambio al script y vuelve a desplegar con `npm run deploy -- --only=monitoring` en `scripts/`.

## 7. Verificación

Usa la URL del API Gateway (`<api-url>`) obtenida con `terraform -chdir=terraform output -raw api_endpoint`.

Sin token debe responder `401` (lo rechaza el JWT Authorizer antes de llegar al ALB):

```bash
curl.exe -i <api-url>/stores
```

Con un access token válido de Entra ID debe responder `200` desde el BFF:

```bash
curl.exe -i -H "Authorization: Bearer <access-token>" <api-url>/stores
```

Las métricas del BFF no deben ser accesibles desde fuera (sin token responde `401`, y con token el ALB responde `403`):

```bash
curl.exe -i <api-url>/actuator/prometheus
```

> En Linux/macOS usa `curl` en lugar de `curl.exe`.

Obtén las URLs públicas y ábrelas en el navegador:

```bash
terraform -chdir=terraform output -raw frontend_url
terraform -chdir=terraform output -raw kafka_ui_url
terraform -chdir=terraform output -raw grafana_url
```

- **Frontend**: login con Entra ID.
- **Kafka UI** (`https://kafka.martin-romero.cl`): login con usuario y contraseña, muestra el cluster `et-aws`.
- **Grafana** (`https://monitoring.martin-romero.cl`): login con usuario y contraseña.

## 7.1 Demo de scale-out (node group `processing`)

Cada node group arranca con 1 nodo y admite hasta `eks_node_group_max_size` (2 por defecto). Terraform ignora los
cambios de `desired_size`, así que el escalado manual no se revierte en el próximo `apply`. Con 5 EC2 + 2 nodos, el
nodo extra deja 8 instancias, dentro del límite de AWS Academy.

Estado inicial:

```bash
kubectl get nodes -L workload,topology.kubernetes.io/zone
kubectl -n et-sales get pods -o wide
```

Agrega un nodo al grupo `processing`:

```bash
aws eks update-nodegroup-config --cluster-name et-sales-eks --nodegroup-name et-sales-eks-processing --scaling-config minSize=1,maxSize=2,desiredSize=2
kubectl get nodes -L workload,topology.kubernetes.io/zone -w
```

Tarda unos 2–3 minutos. Cómo hace bootstrap el nodo:

1. EKS sube el `desiredCapacity` del Auto Scaling group del node group administrado.
2. El ASG lanza una EC2 con la AMI AL2023 optimizada para EKS y el launch template que genera EKS. Ese template
   inyecta el `NodeConfig` de `nodeadm`: endpoint, CA y nombre del cluster.
3. `nodeadm` configura y arranca kubelet, que se registra en el API server con `LabRole` (mapeado en el access entry
   del node group).
4. El DaemonSet `aws-node` (VPC CNI) le asigna IPs de la subred privada, y `kube-proxy` y el DaemonSet de Alloy
   (`k8s/monitoring`) se programan solos.
5. El nodo pasa a `Ready` con el label `workload=processing`.

Redistribuye la capacidad. Kubernetes no mueve los pods que ya corren; hay que agregar réplicas:

```bash
kubectl -n et-sales scale deploy sale-validator --replicas=2
kubectl -n et-sales get pods -o wide -l app=sale-validator
```

La `topologySpreadConstraint` de `k8s/sale-validator.yaml` deja la 2.ª réplica en el nodo nuevo. En Kafka UI
(*Consumers* → `sales-validator`) las 3 particiones de `ventas-raw` quedan repartidas entre 2 miembros.

Límites a declarar en la demo:
- `sale-validator` escala hasta 3 réplicas, una por partición.
- `sale-processor` se mantiene en 1 réplica (estrategia `Recreate`): su store de deduplicación vive en el pod
  (RocksDB + changelog).
- No hay Cluster Autoscaler ni HPA: AWS Academy no permite crear el rol IAM/IRSA que requiere.
- Si escalas el grupo `api`, el nodo nuevo entra solo al target group del ALB, porque el ASG está enlazado a él.

Vuelve al estado inicial:

```bash
kubectl -n et-sales scale deploy sale-validator --replicas=1
aws eks update-nodegroup-config --cluster-name et-sales-eks --nodegroup-name et-sales-eks-processing --scaling-config minSize=1,maxSize=2,desiredSize=1
```

## 8. Destrucción completa

Elimina los recursos de Kubernetes (opcional: ninguno crea recursos AWS fuera de Terraform):

```bash
kubectl delete -k k8s/monitoring --ignore-not-found
kubectl delete -k k8s --ignore-not-found
```

Destruye toda la infraestructura (EKS, nodos, add-ons, ECR con imágenes, ALB, API Gateway, RDS, EC2 y VPC):

```bash
terraform -chdir=terraform destroy
```

## Notas

- El cluster no usa EKS Auto Mode, Karpenter ni AWS Load Balancer Controller, y ningún manifiesto usa
  `Service type: LoadBalancer` ni volúmenes persistentes: todo recurso AWS está en el estado de Terraform.
- Kafka UI detrás de API Gateway tiene un timeout de 30 s y respuestas con buffer: el seguimiento en vivo de mensajes
  puede cortarse. Para eso usa un túnel SSM (`aws ssm start-session --document-name AWS-StartPortForwardingSession`).
- Nunca commitees `k8s/config.env`, `k8s/monitoring/config.env`, `scripts/.env`, los `.env` de `deploy/` ni `terraform.tfvars` con secretos.
  Si editaste `ECR_REGISTRY` en `k8s/kustomization.yaml`, recuerda no subir el ID de tu cuenta AWS al repositorio.
