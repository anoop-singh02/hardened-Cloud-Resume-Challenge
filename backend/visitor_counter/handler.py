"""
Visitor counter Lambda for the Cloud Resume Challenge.

Atomically increments a counter in DynamoDB and returns the new
total. Uses UpdateItem with ADD instead of get-then-put, so
concurrent requests can't race each other into an undercount.
"""
import json
import os

import boto3

TABLE_NAME = os.environ.get("TABLE_NAME", "cloud-resume-visitor-counter")
COUNTER_ID = "global"

# AWS_REGION is set automatically by the Lambda runtime in production.
# Explicit fallback here so this also runs locally/under test without
# relying on a shell-level AWS config existing.
dynamodb = boto3.resource(
    "dynamodb", region_name=os.environ.get("AWS_REGION", "us-east-1")
)


def lambda_handler(event, context):
    table = dynamodb.Table(TABLE_NAME)

    response = table.update_item(
        Key={"id": COUNTER_ID},
        UpdateExpression="ADD visits :inc",
        ExpressionAttributeValues={":inc": 1},
        ReturnValues="UPDATED_NEW",
    )

    count = int(response["Attributes"]["visits"])

    return {
        "statusCode": 200,
        "headers": {
            "Content-Type": "application/json",
            "Access-Control-Allow-Origin": "*",
            "Cache-Control": "no-store",
        },
        "body": json.dumps({"count": count}),
    }
