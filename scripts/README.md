# Despliegue automático de las EC2

Script en Node.js (ES Modules, AWS SDK v3) que automatiza lo descrito en `DEPLOY_KAFKA.md` y en `DEPLOY_EKS.md` §6–7.
Despliega en las EC2 creadas por Terraform:

| Target | Hosts | Qué hace |
|---|---|---|
| `monitoring` | `ec2-monitoring` | Prometheus, Loki y Grafana (`deploy/monitoring`) |
| `kafka` | `ec2-zookeeper`, `ec2-broker-1`, `ec2-broker-2` | ZooKeeper y Kafka UI (subred pública), los 2 brokers (`deploy/broker`, subredes privadas), creación de los 6 topics y el generador de ventas de prueba en `ec2-broker-1` |
| `frontend` | `ec2-frontend` | Build y arranque del frontend (`deploy/frontend`) |
| `agent` | `ec2-zookeeper`, `ec2-broker-1`, `ec2-broker-2`, `ec2-monitoring` | Alloy + node-exporter (`deploy/agent`), después de `monitoring` |

## Cómo funciona

1. Busca las instancias `running` por la etiqueta `Name` y obtiene sus IP privadas.
2. Genera los `.env` remotos a partir de `deploy/<servicio>/.env.example`, completándolos con las IP y con los valores de
   `scripts/.env`.
3. Empaqueta `deploy/` y `frontend/` (sin `node_modules`, `dist` ni `.env`) y sube el paquete y los `.env` a
   `s3://actividad-devops/runs/<timestamp>/`.
4. Por SSM Run Command, cada EC2 descarga esos archivos con URL prefirmadas (no necesita git ni AWS CLI) en `/opt/et` y
   ejecuta `docker compose`. `monitoring`, `kafka` y `frontend` corren en paralelo; `agent` va al final.
5. Siempre instala el sitio de Nginx (proxy HTTP) y, salvo `--no-tls`, emite el certificado con Certbot (los registros DNS `A` ya deben apuntar a
   las Elastic IP); con `--no-tls`, si ya existe un certificado lo reinstala para no perder HTTPS.
6. Con el target `kafka`, una vez creados los topics deja corriendo `deploy/broker/generate-sales.py` en `ec2-broker-1`
   como servicio transitorio de systemd (`et-sales-generator`): sigue activo al cerrar la sesión SSM, se reinicia si
   falla y cada redespliegue reemplaza la copia anterior, incluida una lanzada a mano con `nohup`. Con
   `--no-generator` solo se detiene. En el broker: `journalctl -u et-sales-generator -f` para seguirlo y
   `sudo systemctl stop et-sales-generator` para pararlo.
7. Al terminar, borra `runs/<timestamp>/` del bucket, incluso si algo falla.

Los secretos nunca se imprimen ni viajan en el texto del comando SSM; solo se publican en S3 durante la ejecución.

## Uso

```powershell
cd scripts
npm install
Copy-Item .env.example .env   # completa los valores; .env está en .gitignore
npm test                      # pruebas unitarias (node:test)
npm run deploy:dry-run        # valida la configuración, busca las EC2 y arma el paquete sin desplegar
npm run deploy                # despliega todo
npm run deploy -- --only=monitoring,agent
npm run deploy -- --only=frontend,kafka,monitoring
npm run deploy:http            # sin Certbot (equivale a -- --no-tls)
npm run deploy -- --only=kafka --no-generator   # Kafka sin dejar el generador de ventas corriendo
```

> TLS está activado por defecto: `npm run deploy` instala Nginx y emite o conserva los certificados con Certbot
> (`--keep-until-expiring`, no se piden de nuevo mientras sigan vigentes). Para omitirlo usa `--no-tls`.
>
> Con `npm run`, los flags van **después de `--`**. Si escribes `npm run deploy --no-tls`, npm se queda con el flag; el
> script lo detecta y se detiene con un error. `--only` sin `--` **no** se puede detectar (npm lo consume sin avisar) y
> se desplegaría todo. Con `node main.js ...` no hace falta el `--`.

Requisitos: Node.js 22 o superior, `tar` en el `PATH` (incluido en Windows 10+), credenciales vigentes de AWS Academy
(`~/.aws/credentials` o variables `AWS_*`) y el bucket `actividad-devops` en la región `AWS_REGION`. Las cuatro EC2
deben estar en ejecución, porque los `.env` necesitan las IP privadas de todas.

## Estructura

```
main.js            orquestador: carga la configuración y llama a los módulos
lib/               configuración, clientes AWS, instancias, paquete/S3, SSM, generación de .env y logs
deployers/         un módulo por target (envFiles + deploy), preparación del host y TLS
test/              pruebas de configuración y de generación de .env
```
