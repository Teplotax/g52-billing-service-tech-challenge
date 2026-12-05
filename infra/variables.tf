variable "environment" {
  type = string
}

variable "aws_region" {
  type    = string
  default = "us-east-1"
}

variable "cluster_name" {
  type = string
}

variable "service" {
  type    = string
  default = "billing-service"
}

variable "namespace" {
  type    = string
  default = "billing"
}

variable "subnet_ids" {
  type = list(string)
}

variable "rds_clients_security_group_name" {
  type = string
}

variable "engine_version" {
  type    = string
  default = "16"
}

variable "instance_class" {
  type    = string
  default = "db.t4g.micro"
}

variable "db_name" {
  type    = string
  default = "billing"
}

variable "db_username" {
  type    = string
  default = "billing"
}
