variable "region" { default = "us-east-1" }
variable "environment" { default = "portfolio" }
variable "api_image" { type = string }
variable "web_image" { type = string }
variable "certificate_arn" {
  type        = string
  description = "Existing ACM certificate ARN in this region; DNS and certificate validation are managed separately."
}
variable "frontend_url" {
  type = string
  validation {
    condition     = startswith(var.frontend_url, "https://")
    error_message = "Production requires an HTTPS frontend URL."
  }
}
variable "desired_count" { default = 2 }
variable "smtp_host" { default = "localhost" }
variable "smtp_port" { default = 587 }
variable "mail_enabled" { default = false }
variable "stripe_secret_arn" {
  type        = string
  description = "Existing Secrets Manager JSON secret with stripe_key and stripe_webhook. Use test-only credentials for this portfolio."
}
variable "stripe_prices" {
  type    = map(string)
  default = { starter = "", growth = "", enterprise = "" }
}
