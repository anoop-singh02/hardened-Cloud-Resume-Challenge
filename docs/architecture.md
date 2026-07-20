# Architecture notes

A short case-study write-up, structured around the AWS Well-Architected
Framework's five pillars. This is the doc to point an interviewer at — it's
meant to show reasoning, not just list services.

## Operational excellence

- Infrastructure is 100% Terraform, split into five single-purpose modules
  (`database`, `waf`, `api`, `frontend`, `monitoring`) rather than one flat
  file — each one can be reasoned about, tested, and changed independently.
- Remote state (S3 + DynamoDB lock) means `terraform apply` is safe to run
  from CI without state conflicts, and state isn't sitting on a laptop.
- `terraform-plan.yml` runs `fmt`, `validate`, and `plan` on every PR that
  touches infrastructure — a plan is visible in the PR *before* anything
  merges to main and deploys.
- CloudWatch alarms on Lambda errors/throttles route to SNS/email, so a
  broken deploy doesn't sit silently broken.

## Security

- **IAM least privilege:** the Lambda execution role has exactly two
  permissions — `dynamodb:UpdateItem` and `dynamodb:GetItem` — scoped to one
  table ARN. Not `dynamodb:*`, not `Resource = "*"`. This is the single
  easiest thing to get wrong in a hurry, and the easiest thing to point to
  as evidence you didn't.
- **No public S3:** the bucket blocks all public access; CloudFront reaches
  it via Origin Access Control, so the only path to the content is through
  CloudFront (and therefore through WAF).
- **WAF:** an IP-based rate limit (500 req / 5 min) plus AWS's managed
  common rule set sit in front of CloudFront.
- **No long-lived credentials in CI:** GitHub Actions assumes an IAM role
  via OIDC rather than storing an AWS access key as a repo secret. One-time
  setup, if your AWS account doesn't already have a GitHub OIDC provider:

  ```
  aws iam create-open-id-connect-provider \
    --url https://token.actions.githubusercontent.com \
    --client-id-list sts.amazonaws.com \
    --thumbprint-list 6938fd4d98bab03faadb97b34396831e3780aea
  ```

  Then a role with this trust policy (replace the account ID, org, and
  repo name):

  ```json
  {
    "Version": "2012-10-17",
    "Statement": [
      {
        "Effect": "Allow",
        "Principal": {
          "Federated": "arn:aws:iam::<ACCOUNT_ID>:oidc-provider/token.actions.githubusercontent.com"
        },
        "Action": "sts:AssumeRoleWithWebIdentity",
        "Condition": {
          "StringEquals": {
            "token.actions.githubusercontent.com:aud": "sts.amazonaws.com"
          },
          "StringLike": {
            "token.actions.githubusercontent.com:sub": "repo:<GITHUB_ORG>/<REPO_NAME>:*"
          }
        }
      }
    ]
  }
  ```

## Reliability

- DynamoDB point-in-time recovery is on — the counter can be restored to
  any point in the last 35 days if something corrupts it.
- The atomic `UpdateItem ADD` avoids the classic get-then-put race
  condition, so concurrent requests can't undercount.
- `custom_error_response` on CloudFront routes 404s back to `index.html`,
  so a bad path doesn't dead-end on a raw S3 XML error page.

## Performance efficiency

- CloudFront's AWS-managed `CachingOptimized` policy caches static assets
  at the edge; only the `/count` API call hits Lambda on every load.
- HTTP API (API Gateway v2) instead of REST API (v1) — lower latency,
  lower cost, and this project doesn't need REST-API-only features like
  request validation or usage plans.

## Cost optimization

- Lambda, DynamoDB (on-demand billing), and API Gateway all fall inside
  AWS's permanent always-free monthly service allowances at this traffic
  level — this project is designed to cost close to $0 in compute.
- The real, non-zero costs are the Route 53 hosted zone (~$0.50/month
  flat) and WAF (a small per-rule + per-request charge). Both are covered
  by the `monthly_budget_usd` AWS Budget, which alerts by email at 80% of
  actual spend and 100% of forecasted spend — so a misconfiguration shows
  up as an email, not a surprise bill weeks later.

## Where to take this next

The base build proves cloud fundamentals; extending it is what makes it
a differentiated project rather than the same S3-plus-counter site every
other applicant also built. Reusing this exact infra pattern (Terraform +
Lambda + DynamoDB + GitHub Actions OIDC), a natural next build is one of:

- **A URL shortener with click analytics** — same shape, adds a second
  DynamoDB access pattern and basic aggregation.
- **An event-driven image thumbnailer** — S3 upload triggers a Lambda via
  event notification, demonstrates async/event-driven design instead of
  request/response.
- **A cost-anomaly detector** — CloudWatch + Cost Explorer API + SNS,
  directly reuses the alerting pattern already in the `monitoring` module.

Pick one, not all three — depth on one beats breadth across three
half-finished ones.

## Lessons learned

_Fill this in once you've actually deployed it. What broke? What took
longer than expected? What would you do differently on the next one? This
section is usually the most interesting thing an interviewer reads —
"here's what I ran into and how I fixed it" is a better story than "it
worked first try."_
