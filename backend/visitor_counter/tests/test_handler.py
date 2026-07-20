import json
import os

os.environ["TABLE_NAME"] = "test-visitor-counter"

import boto3
import pytest
from moto import mock_aws


@pytest.fixture
def dynamodb_table():
    with mock_aws():
        client = boto3.resource("dynamodb", region_name="us-east-1")
        client.create_table(
            TableName="test-visitor-counter",
            KeySchema=[{"AttributeName": "id", "KeyType": "HASH"}],
            AttributeDefinitions=[{"AttributeName": "id", "AttributeType": "S"}],
            BillingMode="PAY_PER_REQUEST",
        )
        yield client


def test_first_visit_returns_one(dynamodb_table):
    from handler import lambda_handler

    response = lambda_handler({}, None)
    body = json.loads(response["body"])

    assert response["statusCode"] == 200
    assert body["count"] == 1


def test_counter_increments_across_calls(dynamodb_table):
    from handler import lambda_handler

    lambda_handler({}, None)
    lambda_handler({}, None)
    third = lambda_handler({}, None)
    body = json.loads(third["body"])

    assert body["count"] == 3


def test_response_has_cors_header(dynamodb_table):
    from handler import lambda_handler

    response = lambda_handler({}, None)

    assert response["headers"]["Access-Control-Allow-Origin"] == "*"
