// This file is OVERWRITTEN on every deploy by the deploy-frontend.yml
// workflow, which injects the real API Gateway URL from a repo
// secret. This checked-in copy is just a local-dev placeholder so
// index.html doesn't error out if you open it before deploying.
window.API_ENDPOINT = "";
