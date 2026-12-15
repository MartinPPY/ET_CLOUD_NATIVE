output "cluster_endpoint" {
  description = "Endpoint of the Kubernetes API server"
  value       = aws_eks_cluster.main.endpoint
}

output "cluster_name" {
  description = "Name of the EKS cluster"
  value       = aws_eks_cluster.main.name
}

output "cluster_security_group_id" {
  description = "Security group shared by the control plane and the managed nodes"
  value       = aws_eks_cluster.main.vpc_config[0].cluster_security_group_id
}

output "node_group_autoscaling_groups" {
  description = "Auto Scaling group name of each node group, keyed by workload"
  value       = { for key, group in aws_eks_node_group.main : key => group.resources[0].autoscaling_groups[0].name }
}
