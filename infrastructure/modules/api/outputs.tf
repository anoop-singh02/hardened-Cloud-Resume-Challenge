output "api_endpoint" {
  value = aws_apigatewayv2_stage.default.invoke_url
}

output "api_execution_arn" {
  value = aws_apigatewayv2_api.visitor_counter.execution_arn
}

output "function_name" {
  value = aws_lambda_function.visitor_counter.function_name
}
