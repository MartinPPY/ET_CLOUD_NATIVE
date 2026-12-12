mock_provider "aws" {}

variables {
  db_name           = "sales_db"
  engine_version    = "16"
  instance_class    = "db.t3.micro"
  name_prefix       = "test"
  password          = "test-only-password"
  security_group_id = "sg-test"
  subnet_ids        = ["subnet-a", "subnet-b"]
  username          = "sales_user"
}

run "private_postgres" {
  command = apply

  module {
    source = "./modules/database"
  }

  assert {
    condition     = aws_db_instance.main.engine == "postgres" && aws_db_instance.main.engine_version == "16"
    error_message = "The database must be PostgreSQL 16, as in the backend."
  }

  assert {
    condition     = aws_db_instance.main.publicly_accessible == false
    error_message = "The database must not be public."
  }

  assert {
    condition     = length(aws_db_subnet_group.main.subnet_ids) == 2
    error_message = "The database needs subnets in two availability zones."
  }
}
