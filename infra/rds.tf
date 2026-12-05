data "aws_subnet" "selected" {
  for_each = toset(var.subnet_ids)
  id       = each.value
}

# sg de clientes de banco criado no g52-infra-rds; os nós do eks já anexam
data "aws_security_group" "db_clients" {
  name   = var.rds_clients_security_group_name
  vpc_id = data.aws_subnet.selected[var.subnet_ids[0]].vpc_id
}

locals {
  db_identifier = "g52-rds-billing-${var.environment}"
}

resource "aws_db_subnet_group" "this" {
  name       = local.db_identifier
  subnet_ids = var.subnet_ids
}

resource "aws_security_group" "rds" {
  name        = "${local.db_identifier}-sg"
  description = "RDS ${local.db_identifier}"
  vpc_id      = data.aws_subnet.selected[var.subnet_ids[0]].vpc_id
}

resource "aws_vpc_security_group_ingress_rule" "postgres" {
  security_group_id            = aws_security_group.rds.id
  referenced_security_group_id = data.aws_security_group.db_clients.id
  ip_protocol                  = "tcp"
  from_port                    = 5432
  to_port                      = 5432
  description                  = "Postgres a partir dos nos do EKS"
}

resource "aws_db_parameter_group" "this" {
  name   = local.db_identifier
  family = "postgres${split(".", var.engine_version)[0]}"

  parameter {
    name  = "rds.force_ssl"
    value = "1"
  }
}

resource "random_password" "master" {
  length           = 32
  special          = true
  override_special = "!#%^*-_=+"
}

resource "aws_db_instance" "this" {
  identifier     = local.db_identifier
  engine         = "postgres"
  engine_version = var.engine_version
  instance_class = var.instance_class

  db_name  = var.db_name
  username = var.db_username
  password = random_password.master.result

  allocated_storage     = 20
  max_allocated_storage = 50
  storage_type          = "gp3"
  storage_encrypted     = true

  db_subnet_group_name   = aws_db_subnet_group.this.name
  vpc_security_group_ids = [aws_security_group.rds.id]
  parameter_group_name   = aws_db_parameter_group.this.name
  publicly_accessible    = false

  backup_retention_period = 1
  apply_immediately       = true

  deletion_protection      = false
  skip_final_snapshot      = true
  delete_automated_backups = true
}

resource "aws_secretsmanager_secret" "credentials" {
  name                    = "${local.db_identifier}/credentials"
  recovery_window_in_days = 0
}

resource "aws_secretsmanager_secret_version" "credentials" {
  secret_id = aws_secretsmanager_secret.credentials.id
  secret_string = jsonencode({
    engine   = "postgres"
    host     = aws_db_instance.this.address
    port     = aws_db_instance.this.port
    dbname   = var.db_name
    username = var.db_username
    password = random_password.master.result
  })
}

locals {
  politicas_extras = []
  config_extra     = {}
}
