# Despliegue manual de Kafka

## 1. Obtener IDs e IPs desde tu computador

```powershell
terraform -chdir=terraform output ec2_instances
```
Muestra el ID y la IP privada de `ec2-zookeeper` y `ec2-broker-2`.

```powershell
terraform -chdir=terraform output -raw kafka_ui_url; terraform -chdir=terraform output -raw zookeeper_public_ip
```
Muestra la URL pública de Kafka UI (`https://kafka.martin-romero.cl`) y la Elastic IP de `ec2-zookeeper` para configurar el registro DNS `A`.

## 2. Levantar ZooKeeper, Broker 1 y Kafka UI en `ec2-zookeeper`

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
Entra a la carpeta de despliegue de ZooKeeper, Broker 1 y Kafka UI.

```bash
cp .env.example .env
```
Crea el archivo `.env` a partir de la plantilla.

```bash
nano .env
```
Edita `.env` para completar `EC2_ZOOKEEPER_PRIVATE_IP`, `EC2_BROKER_2_PRIVATE_IP`, `KAFKA_UI_USER` y `KAFKA_UI_PASSWORD`.

```bash
sudo docker compose up -d
```
Levanta ZooKeeper, Broker 1 y Kafka UI en segundo plano (Kafka UI escucha solo en `127.0.0.1:8080`).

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
Verifica que `et-zookeeper`, `et-kafka-broker-1` y `et-kafka-ui` estén activos y saludables.

```bash
exit
```
Cierra la sesión en `ec2-zookeeper`.

## 3. Levantar Broker 2 en `ec2-broker-2`

```powershell
aws ssm start-session --target <ID_EC2_BROKER_2>
```
Abre una sesión en `ec2-broker-2`.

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
cd ~/et/deploy/broker-2
```
Entra a la carpeta de despliegue del Broker 2.

```bash
cp .env.example .env
```
Crea el archivo `.env` a partir de la plantilla.

```bash
nano .env
```
Edita `.env` para completar `EC2_ZOOKEEPER_PRIVATE_IP` y `EC2_BROKER_2_PRIVATE_IP`.

```bash
sudo docker compose up -d
```
Levanta el Broker 2 conectado al ZooKeeper de `ec2-zookeeper`.

```bash
sudo docker compose ps
```
Verifica que `et-kafka-broker-2` esté activo y saludable.

```bash
exit
```
Cierra la sesión en `ec2-broker-2`.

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
Crea los 6 topics del proyecto con replicación en ambos brokers y muestra su configuración.

```bash
sudo docker exec -e KAFKA_OPTS= et-kafka-broker-1 kafka-topics --bootstrap-server localhost:9092 --list
```
Confirma que los 6 topics quedaron creados en el cluster.

```bash
exit
```
Cierra la sesión en `ec2-zookeeper`.
