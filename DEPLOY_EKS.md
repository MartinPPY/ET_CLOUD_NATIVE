# Despliegue en EKS (AWS Academy)

Guía paso a paso para levantar la infraestructura con Terraform, publicar las imágenes en ECR, desplegar los
microservicios en EKS y subir el frontend a S3/CloudFront. Los comandos están en **PowerShell** (Windows); al final de
cada bloque se indica la variante **bash** cuando difiere.

```
Navegador ─► CloudFront ─► S3 (et-cloud-native-frontend)
    │
    └─► API Gateway (HTTP API, JWT Authorizer Entra ID) ─► VPC Link ─► ALB interno
            ├─ /*          ─► NodePort 30080 ─► nodo "api":        Administrador (BFF) ─► Venta ─► RDS PostgreSQL
            └─ /kafka-ui/* ─► ec2-zookeeper:8080 (Kafka UI, login Entra ID)
                                         nodo "processing": SaleValidator + SaleProcessor ◄─► Kafka (EC2)
```

## 0. Requisitos

- AWS CLI v2, Terraform ≥ 1.14, kubectl, Docker y Node.js 20+.
- Credenciales del Learner Lab cargadas (AWS Details → AWS CLI) en `~/.aws/credentials`. Caducan con la sesión.
- Microsoft Entra ID:
  - App registration **API** (BFF): expone `Sales.Read` y `Sales.Write`; en su manifiesto
    `"accessTokenAcceptedVersion": 2` (el JWT Authorizer valida el issuer `.../v2.0`).
  - App registration **SPA** (frontend): redirect URI `<frontend_url>/redirect.html` (se conoce tras el paso 1).
  - App registration **Web** (Kafka UI): redirect URI `<kafka_ui_url>/login/oauth2/code/azure` y un client secret.

## 1. Infraestructura con Terraform

```powershell
cd terraform
```
Entra al directorio de la configuración de Terraform.

```powershell
$env:TF_VAR_db_password = Read-Host "Contraseña de la base de datos" -MaskInput
```
Pide la contraseña de RDS sin mostrarla ni guardarla en disco (bash: `read -rs TF_VAR_db_password; export TF_VAR_db_password`).

```powershell
$env:TF_VAR_entra_tenant_id = "<tenant-id>"; $env:TF_VAR_entra_api_client_id = "<api-client-id>"
```
Define el tenant y el client ID de la API que usa el JWT Authorizer (bash: `export TF_VAR_entra_tenant_id=...`).

```powershell
terraform init
```
Descarga el provider AWS y registra los módulos.

```powershell
terraform plan -out tfplan
```
Muestra los recursos a crear (VPC, RDS, EC2 Kafka, EKS, ECR, ALB, API Gateway, S3 y CloudFront) y guarda el plan.

```powershell
terraform apply tfplan
```
Crea la infraestructura (EKS y CloudFront tardan ~15 min).

```powershell
$ECR = terraform output -raw ecr_registry; $CLUSTER = terraform output -raw eks_cluster_name; $REGION = "us-east-1"
```
Guarda en variables el registro ECR, el nombre del cluster y la región para los pasos siguientes.

```powershell
cd ..
```
Vuelve a la raíz del repositorio.

> Si `terraform apply` falla al crear el VPC Link (restricción de AWS Academy), aplica de nuevo con
> `-var alb_internal=false`: el ALB pasa a público y API Gateway lo llama por internet.

## 2. Kafka en EC2

Las EC2 `ec2-zookeeper` y `ec2-broker-2` ejecutan los stacks de `deploy/zookeeper` y `deploy/broker-2`.

```powershell
terraform -chdir=terraform output ec2_instances
```
Muestra el ID e IP privada de cada EC2 para completar los `.env` de `deploy/`.

```powershell
aws ssm start-session --target <ec2-zookeeper-id>
```
Abre una sesión en la EC2 sin SSH ni puertos públicos; ahí copia `deploy/zookeeper` junto con `deploy/jmx` (el
compose monta `../jmx` para el exporter JMX de Prometheus), crea su `.env` desde
`.env.example` (incluido el client secret de Kafka UI) y ejecuta `docker compose up -d`. Repite en `ec2-broker-2`
con `deploy/broker-2` y luego crea los topics con `docker compose --profile init run --rm kafka-init` en
`ec2-zookeeper`.

## 3. Conexión al cluster EKS

```powershell
aws eks update-kubeconfig --region $REGION --name $CLUSTER
```
Agrega el cluster al kubeconfig local; quien ejecutó Terraform ya es administrador del cluster.

```powershell
kubectl get nodes -L workload
```
Verifica los 2 nodos y su etiqueta `workload` (`api` y `processing`).

## 4. Imágenes en ECR

```powershell
aws ecr get-login-password --region $REGION | docker login --username AWS --password-stdin $ECR
```
Autentica Docker contra el registro ECR de la cuenta.

```powershell
docker build -t "$ECR/et-sales/administrador:latest" backend/Administrador
```
Construye la imagen del BFF etiquetada con su repositorio ECR.

```powershell
docker build -t "$ECR/et-sales/venta:latest" backend/Venta
```
Construye la imagen del MS CRUD.

```powershell
docker build -t "$ECR/et-sales/sale-validator:latest" backend/SaleValidator
```
Construye la imagen del Procesador 1 (validación).

```powershell
docker build -t "$ECR/et-sales/sale-processor:latest" backend/SaleProcessor
```
Construye la imagen del Procesador 2 (negocio, Kafka Streams).

```powershell
foreach ($s in "administrador","venta","sale-validator","sale-processor") { docker push "$ECR/et-sales/${s}:latest" }
```
Sube las cuatro imágenes a ECR (bash: `for s in administrador venta sale-validator sale-processor; do docker push "$ECR/et-sales/$s:latest"; done`).

## 5. Despliegue de los microservicios

```powershell
Copy-Item k8s/config.env.example k8s/config.env
```
Crea la configuración no secreta (ignorada por git); complétala con `terraform output` (Kafka, RDS, Entra ID, CORS).

```powershell
kubectl apply -f k8s/namespace.yaml
```
Crea el namespace `et-sales`.

```powershell
$DB_USER = terraform -chdir=terraform output -raw db_username; kubectl create secret generic venta-db -n et-sales --from-literal=SPRING_DATASOURCE_USERNAME=$DB_USER --from-literal=SPRING_DATASOURCE_PASSWORD=$env:TF_VAR_db_password
```
Crea el Secret con las credenciales de RDS a partir de las variables ya cargadas, sin escribirlas en archivos.

```powershell
kubectl kustomize k8s | ForEach-Object { $_ -replace 'ECR_REGISTRY', $ECR } | kubectl apply -f -
```
Renderiza los manifiestos, reemplaza el registro ECR y los aplica (bash: `kubectl kustomize k8s | sed "s|ECR_REGISTRY|$ECR|g" | kubectl apply -f -`).

```powershell
kubectl get pods -n et-sales -o wide
```
Confirma que Administrador y Venta corren en el nodo `api`, y SaleValidator y SaleProcessor en `processing`.

```powershell
kubectl rollout restart deployment -n et-sales
```
Fuerza que los pods descarguen de nuevo la etiqueta `latest` tras publicar imágenes nuevas.

## 6. Frontend en S3 + CloudFront

```powershell
$API = terraform -chdir=terraform output -raw api_endpoint; $WEB = terraform -chdir=terraform output -raw frontend_url
```
Obtiene la URL pública del API Gateway y la URL HTTPS de CloudFront.

```powershell
$env:VITE_API_BASE_URL = $API; $env:VITE_ENTRA_REDIRECT_URI = "$WEB/redirect.html"; $env:VITE_ENTRA_POST_LOGOUT_REDIRECT_URI = "$WEB/"
```
Configura el build para usar el API Gateway y las redirect URI de CloudFront (el resto de `VITE_*` va en `frontend/.env.local`).

```powershell
npm --prefix frontend ci; npm --prefix frontend run build
```
Instala dependencias y genera `frontend/dist`.

```powershell
aws s3 sync frontend/dist "s3://$(terraform -chdir=terraform output -raw frontend_bucket)" --delete
```
Sube el build al bucket privado y elimina archivos antiguos.

```powershell
aws cloudfront create-invalidation --distribution-id (terraform -chdir=terraform output -raw cloudfront_distribution_id) --paths "/*"
```
Invalida la caché de CloudFront para servir la versión nueva.

## 7. Observabilidad

Prometheus, Loki y Grafana corren en `ec2-monitoring` (`deploy/monitoring`). Las EC2 de Kafka entregan métricas JMX
(9404/9405) y de host (node-exporter, 9100), y sus logs de Docker a través de Alloy (`deploy/agent`). En EKS, un DaemonSet
de Alloy (`k8s/monitoring`) envía las métricas de kubelet/cAdvisor, node-exporter, kube-state-metrics y los
microservicios (`/actuator/prometheus`) por *remote write*, y los logs de los pods a Loki. Grafana además lee
CloudWatch (RDS, ALB, API Gateway, NAT, CloudFront y EC2) con las credenciales de `LabInstanceProfile`.

```powershell
terraform -chdir=terraform output -raw monitoring_private_ip; terraform -chdir=terraform output -raw grafana_url
```
Muestra la IP privada de `ec2-monitoring` (destino de los agentes) y la URL pública de Grafana.

En Entra ID, crea un registro de aplicación **Web** para Grafana con la URI de redirección
`<grafana_url>/login/azuread` y un client secret. Opcional: define los app roles `Admin`, `Editor` y `Viewer`
(sin rol, el usuario entra como `Viewer`).

```powershell
aws ssm start-session --target <ec2-monitoring-id>
```
En `ec2-monitoring` copia `deploy/monitoring` y `deploy/agent`. Crea `deploy/monitoring/.env` desde `.env.example`
(IPs privadas, `GRAFANA_ROOT_URL` con `/` final, contraseña de admin y client secret de Grafana) y ejecuta
`docker compose up -d` en `deploy/monitoring`. Luego crea `deploy/agent/.env` con `NODE_NAME=ec2-monitoring` y
ejecuta `docker compose up -d` en `deploy/agent`.

En `ec2-zookeeper` y `ec2-broker-2`, copia `deploy/agent`, crea su `.env` (`NODE_NAME=ec2-zookeeper` o
`ec2-broker-2` y `LOKI_URL` hacia `ec2-monitoring`) y ejecuta `docker compose up -d`. Si los stacks de Kafka ya
estaban corriendo, vuelve a ejecutar `docker compose up -d` en `deploy/zookeeper` y `deploy/broker-2` para cargar el
exporter JMX.

```powershell
Copy-Item k8s/monitoring/config.env.example k8s/monitoring/config.env
```
Crea la configuración de los agentes de EKS; reemplaza `<EC2_MONITORING_PRIVATE_IP>` por la IP privada de `ec2-monitoring`.

```powershell
kubectl apply -k k8s/monitoring; kubectl -n monitoring get pods -o wide
```
Despliega Alloy y node-exporter (uno por nodo) y kube-state-metrics en el namespace `monitoring`.

```powershell
aws ssm start-session --target <ec2-monitoring-id> --document-name AWS-StartPortForwardingSession --parameters "portNumber=9090,localPortNumber=9090"
```
Abre Prometheus en `http://localhost:9090/targets` sin exponerlo: los jobs `kafka-brokers`, `zookeeper`,
`node-exporter` y `alloy-ec2` deben estar `UP`, y `up{job="kubernetes-pods"}` debe devolver los 4 microservicios,
node-exporter y kube-state-metrics.

Los dashboards se aprovisionan en la carpeta **ET Sales**: Resumen, Cluster EKS, Microservicios, Kafka y ZooKeeper,
Infraestructura EC2, Servicios AWS (CloudWatch) y Logs. Se generan con
`node deploy/monitoring/grafana/generate-dashboards.js deploy/monitoring/grafana/provisioning/dashboards`; si los editas en la UI,
lleva el cambio al script.

## 8. Verificación

```powershell
curl.exe -i "$API/stores"
```
Sin token debe responder `401` (lo rechaza el JWT Authorizer antes de llegar al ALB).

```powershell
curl.exe -i -H "Authorization: Bearer <access-token>" "$API/stores"
```
Con un access token válido de Entra ID debe responder `200` desde el BFF.

```powershell
Start-Process "$WEB"; Start-Process (terraform -chdir=terraform output -raw kafka_ui_url)
```
Abre el frontend (login con Entra ID) y Kafka UI (redirige al login de Entra ID y muestra el cluster `et-aws`).

```powershell
Start-Process (terraform -chdir=terraform output -raw grafana_url); curl.exe -i "$API/actuator/prometheus"
```
Abre Grafana (login con Entra ID). Las métricas del BFF no deben ser accesibles desde fuera: sin token, el JWT
Authorizer responde `401`, y con token el ALB responde `403`.

## 9. Destrucción completa

```powershell
kubectl delete -k k8s/monitoring --ignore-not-found; kubectl delete -k k8s --ignore-not-found
```
Elimina los recursos de Kubernetes (opcional: ninguno crea recursos AWS fuera de Terraform).

```powershell
terraform -chdir=terraform destroy
```
Destruye todo: EKS (sin Auto Mode), nodos, add-ons, ECR (con imágenes), ALB, API Gateway, CloudFront, S3 (con el
build), RDS, EC2 y la VPC.

## Notas

- El cluster no usa EKS Auto Mode, Karpenter ni AWS Load Balancer Controller, y ningún manifiesto usa
  `Service type: LoadBalancer` ni volúmenes persistentes: todo recurso AWS está en el estado de Terraform.
- Kafka UI detrás de API Gateway tiene un timeout de 30 s y respuestas con buffer: el seguimiento en vivo de mensajes
  puede cortarse. Para eso usa un túnel SSM (`aws ssm start-session --document-name AWS-StartPortForwardingSession`).
- Nunca commitees `k8s/config.env`, `k8s/monitoring/config.env`, los `.env` de `deploy/` ni `terraform.tfvars` con secretos.
