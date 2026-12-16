# Helm chart `jobradar`

Deploys the application tier of JobRadar v2: gateway, nine Spring Boot services, the Python ranker
and the web app. PostgreSQL (with pgvector), Kafka, Redis and S3 are external: managed services, or
operators such as CloudNativePG and Strimzi ([docs/v2/10-deployment.md](../../../docs/v2/10-deployment.md)).

```bash
helm lint deploy/helm/jobradar --strict
helm template jobradar deploy/helm/jobradar -f deploy/helm/jobradar/values-dev.yaml   # render only
helm upgrade --install jobradar deploy/helm/jobradar -n jobradar --create-namespace \
  -f deploy/helm/jobradar/values-prod.yaml --set global.image.tag=2.0.0
```

| Object | Per | Notes |
| --- | --- | --- |
| Deployment, Service, ServiceAccount, ConfigMap | service | one template each, looping over `values.services`; adding a service is a values change |
| HorizontalPodAutoscaler | ingestion, matching, llm-gateway | CPU; matching never above 6 replicas (partitions of its topics) |
| PodDisruptionBudget | service with > 1 replica | `minAvailable: 1` |
| NetworkPolicy | release + service | default deny; gateway and web only from the ingress controller; llm-gateway only from gateway, profile, matching, tailoring, agent; ranker only from matching; metrics from the monitoring namespace |
| Ingress | release | `/api` → gateway, `/` → web, cert-manager TLS |

Pods run as non-root with a read-only root filesystem, no service-account token, dropped
capabilities and `RuntimeDefault` seccomp; rollouts use `maxUnavailable: 0` with probes on
`/actuator/health/{liveness,readiness}` (`/healthz`, `/readyz` for the ranker).

Secrets are referenced, never rendered: each service reads every key of the Secret
`<service>-secrets` (override with `services.<name>.secretName`). The required keys are listed in
`values.yaml` under `requiredSecretKeys` and printed after install by `NOTES.txt`.

Kubernetes Service names are the component names (`identity-service`, ...), so the internal URLs
match the compose stack; install one release per namespace.
