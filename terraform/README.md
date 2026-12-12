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

## Requisitos

- Terraform 1.14 o superior y AWS CLI.
- Laboratorio de AWS Academy Learner Lab iniciado. Copia las credenciales de **AWS Details > AWS CLI** en
  `~/.aws/credentials`. Son temporales: hay que renovarlas en cada sesión. No las guardes en el repositorio.

## Uso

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

El NAT Gateway cobra por hora mientras existe. Al terminar de trabajar:

```powershell
terraform destroy
```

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

El estado (`terraform.tfstate`) es local y no se versiona. `.terraform.lock.hcl` sí se versiona.
