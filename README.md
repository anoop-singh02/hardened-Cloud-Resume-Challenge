# Cloud Resume Challenge — hardened edition

A serverless resume site on AWS, built to go past the [original Cloud
Resume Challenge](https://cloudresumechallenge.dev/) baseline: least-privilege
IAM, WAF rate limiting, billing/error alarms, and a tested two-workflow
CI/CD pipeline — not just an S3 bucket and a DynamoDB counter.

**Live site:** _add your URL here once deployed_
**Status:** scaffolded, not yet deployed — see [Deploying](#deploying) below

## Why this exists

Most cloud-fundamentals portfolio projects stop at "it works." This one is
built to also answer the questions a reviewer or interviewer actually asks:
*why this IAM policy, what happens if this breaks, what does it cost, how
do you know the deploy succeeded.* The [Architecture](docs/architecture.md)
doc walks through the trade-offs pillar by pillar.

## Architecture

```mermaid
flowchart TD
    U[Visitor] -->|HTTPS| CF[CloudFront]
    WAF[WAF — rate limit + AWS managed rules] -.protects.-> CF
    CF -->|static assets| S3[S3 — private, OAC only]
    CF -->|/count| APIGW[API Gateway HTTP API]
    APIGW --> L[Lambda: visitor_counter]
    L -->|least-privilege role| DDB[(DynamoDB)]
    R53[Route 53] -->|alias| CF
    ACM[ACM cert, us-east-1] -.TLS.-> CF
    L -.errors/throttles.-> SNS[SNS -> email]
    Budget[AWS Budget] -.80% / forecast.-> SNS
```

- **Frontend:** S3 (private, no public access) served through CloudFront via
  Origin Access Control — the bucket itself is never reachable directly.
- **API:** API Gateway HTTP API → Lambda → DynamoDB, using an atomic
  `UpdateItem` so concurrent visits can't race each other into an
  undercount.
- **IaC:** 100% Terraform, modularized (`database`, `waf`, `api`,
  `frontend`, `monitoring`), remote state in S3 with DynamoDB locking.
- **CI/CD:** GitHub Actions, OIDC to AWS (no long-lived access keys),
  tests gate the backend deploy, separate workflow for frontend.
- **Hardening layer:** WAF in front of CloudFront, least-privilege IAM
  (the Lambda role can do exactly two things: `UpdateItem` and `GetItem`
  on one table ARN), a monthly AWS Budget with 80%-actual and
  100%-forecasted alerts, and CloudWatch alarms on Lambda errors/throttles.

## Repo layout

```
frontend/            static site (HTML/CSS/JS)
backend/
  visitor_counter/   Lambda source + pytest suite
infrastructure/
  bootstrap/          one-time: creates the Terraform state bucket + lock table
  modules/            database, waf, api, frontend, monitoring
  *.tf                root module wiring the above together
.github/workflows/    terraform-plan (PRs), deploy-backend, deploy-frontend
docs/architecture.md  Well-Architected-style write-up
```

## Deploying

1. **Bootstrap remote state** (once, with local state):
   ```
   cd infrastructure/bootstrap
   terraform init
   terraform apply -var="state_bucket_name=your-unique-bucket-name"
   ```
   Copy the resulting bucket/table names into `infrastructure/backend.tf`
   (replacing the two `REPLACE-ME` values).

2. **Set your variables:**
   ```
   cd infrastructure
   cp terraform.tfvars.example terraform.tfvars
   # edit terraform.tfvars with your domain, hosted zone ID, email
   ```

3. **Set up OIDC** so GitHub Actions can assume a role in your AWS account
   without stored credentials — see `docs/architecture.md` for the trust
   policy. Add the role ARN as the `AWS_DEPLOY_ROLE_ARN` repo secret.

4. **First deploy, by hand** (subsequent ones go through CI):
   ```
   terraform init
   terraform apply
   ```

5. **Wire up the frontend workflow's secrets** using the `terraform output`
   values: `API_ENDPOINT`, `SITE_BUCKET_NAME`, `CLOUDFRONT_DISTRIBUTION_ID`.

6. Push to `main`. `deploy-backend.yml` and `deploy-frontend.yml` take it
   from there.

## Testing

```
cd backend/visitor_counter
pip install -r requirements-dev.txt
pytest -v
```

Unit tests mock DynamoDB with `moto` — no AWS account needed to run them.
`terraform-plan.yml` runs `fmt -check` + `validate` + `plan` on every PR
that touches `infrastructure/`.

## Cost

Designed to stay near-free at personal-project traffic: Lambda, DynamoDB,
and API Gateway all sit inside AWS's permanent always-free monthly
allowances. The pieces that do cost something — Route 53 hosted zone
(~$0.50/mo), WAF (a few dollars/mo depending on request volume), and
CloudFront (pennies at low traffic) — are covered by the `monthly_budget_usd`
alarm, which emails you at 80% of actual spend and 100% of forecasted spend.

## What I'd add next

- [ ] One of: a URL shortener with click analytics, an event-driven image
      thumbnailer, or a cost-anomaly detector — reusing this same
      infra pattern (see `docs/architecture.md` for notes on why).
- [ ] A short write-up of something that broke during the build and how
      it got fixed — that's usually the most interesting interview answer.
