# Despliegue manual de Kafka

> El script `scripts/` (`npm run deploy -- --only=kafka`) automatiza estos pasos. Esta guía es el procedimiento manual.

Topología:

| Host | Subred | Contenido |
|---|---|---|
| `ec2-zookeeper` | pública (`public-a`, EIP + DNS) | ZooKeeper (2181, solo desde `sg-kafka`) + Kafka UI (Nginx :443) |
| `ec2-broker-1` | privada (`private-a`) | Kafka Broker 1 (`deploy/broker`, `KAFKA_BROKER_ID=1`) |
| `ec2-broker-2` | privada (`private-b`) | Kafka Broker 2 (`deploy/broker`, `KAFKA_BROKER_ID=2`) |

## 1. Obtener IDs e IPs desde tu computador

```powershell
terraform -chdir=terraform output ec2_instances
```
Muestra el ID y la IP privada de `ec2-zookeeper`, `ec2-broker-1` y `ec2-broker-2` (también `terraform output kafka_private_ips`).

```powershell
terraform -chdir=terraform output -raw kafka_ui_url; terraform -chdir=terraform output -raw zookeeper_public_ip
```
Muestra la URL pública de Kafka UI (`https://kafka.martin-romero.cl`) y la Elastic IP de `ec2-zookeeper` para configurar el registro DNS `A`.

## 2. Levantar ZooKeeper y Kafka UI en `ec2-zookeeper`

```powershell
aws ssm start-session --target <ID_EC2_ZOOKEEPER>
```
Abre una sesión en `ec2-zookeeper`.

```bash
sudo apt-get update
```
Actualiza la lista de paquetes del sistema.

```bash
sudo apt-get install -y git
```
Instala Git para descargar los archivos de despliegue.

```bash
git clone https://github.com/MartinPPY/ET_CLOUD_NATIVE.git ~/et
```
Clona el repositorio en la carpeta `~/et`.

```bash
cd ~/et/deploy/zookeeper
```
Entra a la carpeta de despliegue de ZooKeeper y Kafka UI.

```bash
cp .env.example .env
```
Crea el archivo `.env` a partir de la plantilla.

```bash
nano .env
```
Edita `.env` para completar `EC2_BROKER_1_PRIVATE_IP`, `EC2_BROKER_2_PRIVATE_IP`, `KAFKA_UI_USER` y `KAFKA_UI_PASSWORD`.

```bash
sudo docker compose up -d
```
Levanta ZooKeeper y Kafka UI en segundo plano (Kafka UI escucha solo en `127.0.0.1:8080` y se conecta a los brokers cuando estén activos).

```bash
sudo cp nginx/ec2-zookeeper.conf /etc/nginx/sites-available/ec2-zookeeper.conf
sudo ln -sf /etc/nginx/sites-available/ec2-zookeeper.conf /etc/nginx/sites-enabled/ec2-zookeeper.conf
sudo rm -f /etc/nginx/sites-enabled/default
sudo nginx -t && sudo systemctl reload nginx
sudo certbot --nginx -d kafka.martin-romero.cl --redirect
```
Publica Kafka UI en `https://kafka.martin-romero.cl` con TLS (requiere que el registro DNS `A` apunte a `zookeeper_eip`).

```bash
sudo docker compose ps
```
Verifica que `et-zookeeper` y `et-kafka-ui` estén activos y que `et-zookeeper` esté saludable.

```bash
exit
```
Cierra la sesión en `ec2-zookeeper`.

## 3. Levantar los brokers en `ec2-broker-1` y `ec2-broker-2`

Repite este paso en cada broker (son instancias privadas sin IP pública: solo se accede por SSM).

```powershell
aws ssm start-session --target <ID_EC2_BROKER_N>
```
Abre una sesión en `ec2-broker-1` (o `ec2-broker-2`).

```bash
sudo apt-get update
```
Actualiza la lista de paquetes del sistema.

```bash
sudo apt-get install -y git
```
Instala Git para descargar los archivos de despliegue.

```bash
git clone https://github.com/MartinPPY/ET_CLOUD_NATIVE.git ~/et
```
Clona el repositorio en la carpeta `~/et`.

```bash
cd ~/et/deploy/broker
```
Entra a la carpeta de despliegue del broker (la misma en ambos hosts).

```bash
cp .env.example .env
```
Crea el archivo `.env` a partir de la plantilla.

```bash
nano .env
```
Edita `.env` para completar `KAFKA_BROKER_ID` (`1` o `2`), `BROKER_PRIVATE_IP` (IP privada de este host) y `EC2_ZOOKEEPER_PRIVATE_IP`.

```bash
sudo docker compose up -d
```
Levanta el broker conectado al ZooKeeper de `ec2-zookeeper`.

```bash
sudo docker compose ps
```
Verifica que `et-kafka-broker-1` (o `et-kafka-broker-2`) esté activo y saludable.

```bash
exit
```
Cierra la sesión en el broker.

## 4. Crear los topics en `ec2-zookeeper`

```powershell
aws ssm start-session --target <ID_EC2_ZOOKEEPER>
```
Vuelve a abrir una sesión en `ec2-zookeeper` una vez que ambos brokers estén activos.

```bash
cd ~/et/deploy/zookeeper
```
Entra a la carpeta donde está configurado el inicializador de topics.

```bash
sudo docker compose --profile init run --rm kafka-init
```
Espera a que ambos brokers respondan, crea los 6 topics del proyecto con replicación en ambos brokers y muestra su
configuración (`--describe`): cada partición debe tener `Replicas: 1,2` e `Isr: 1,2`.

```bash
exit
```
Cierra la sesión en `ec2-zookeeper`.

## 5. Generar ventas de prueba desde un broker (opcional)

`deploy/broker/generate-sales.py` publica una venta en `ventas-raw` cada 3 segundos y rota entre tres tipos:

| Tipo | `eventTime` | Resultado esperado |
|---|---|---|
| Válida | ahora | `ventas-validadas` → `ventas-procesadas` y agregado en `ventas-agregadas` |
| Tardía dentro de la gracia | ahora − 10 s | Igual que una válida: entra en su ventana (gracia de 15 s) |
| Tardía fuera de la gracia | ahora − 120 s | `ventas-procesadas`, pero queda fuera del agregado y va a `ventas-raw-dlq` como `LATE_EVENT_BEYOND_GRACE` |
| Inválida | rota entre: sin `storeId`, cantidad 0, precio negativo, sin ítems, `eventTime` 1 h en el futuro y JSON mal formado | `ventas-raw-dlq` + `ventas-rechazadas` (etapa `VALIDATION`) |

Solo usa la biblioteca estándar de Python 3, que ya viene en Debian 13. Publica con el `kafka-console-producer` del
contenedor del broker, así que no hay que instalar nada. Cada venta usa como clave su `saleId` (`gen-<uuid>`), igual
que el Outbox.

> Estas ventas no existen en PostgreSQL: el MS CRUD registra `unknown saleId` y las ignora, así que **no aparecen en el
> panel del frontend**. Sirven para ejercitar el pipeline de Kafka (validación, DLQ, agregación, eventos tardíos, lag).
> Para ver ventas en el panel hay que comprar desde el frontend.

> Si despliegas con `scripts/` (target `kafka`), el generador ya queda corriendo en `ec2-broker-1` como servicio
> `et-sales-generator`: síguelo con `sudo journalctl -u et-sales-generator -f` y detenlo con
> `sudo systemctl stop et-sales-generator` (o redespliega con `--no-generator`). Los pasos siguientes son para
> ejecutarlo a mano; no lo lances dos veces en paralelo si no quieres duplicar el ritmo de ventas.

```powershell
aws ssm start-session --target <ID_EC2_BROKER_N>
```
Abre una sesión en `ec2-broker-1` o `ec2-broker-2`.

```bash
cd ~/et/deploy/broker && git pull
```
Entra a la carpeta del broker y trae la última versión del script. Si el host se desplegó con `scripts/`, la carpeta
es `/opt/et/deploy/broker`.

```bash
sudo python3 generate-sales.py
```
Publica una venta cada 3 s en el orden válida → tardía → inválida hasta que lo detengas con `Ctrl+C`; al salir
muestra cuántas envió de cada tipo. El contenedor del broker (`et-kafka-broker-<id>`) se detecta solo.

```bash
sudo nohup python3 generate-sales.py > /tmp/generate-sales.log 2>&1 &
```
Lo deja corriendo en segundo plano aunque cierres la sesión SSM. Revisa el avance con `tail -f /tmp/generate-sales.log`
y detenlo con `sudo pkill -f generate-sales.py`.

Opciones útiles: `--interval 1` (más rápido), `--count 30` (se detiene solo), `--mode random` (60 % válidas,
20 % tardías, 20 % inválidas) y `--dry-run` (muestra los eventos sin publicarlos).
