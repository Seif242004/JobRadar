{{/*
Shared helpers. A "service" below is one entry of .Values.services merged over .Values.defaults
by jobradar.service, so every template sees the same effective values.
*/}}

{{- define "jobradar.chart" -}}
{{- printf "%s-%s" .Chart.Name .Chart.Version | replace "+" "_" | trunc 63 | trimSuffix "-" -}}
{{- end -}}

{{/* Labels common to every object of the release. */}}
{{- define "jobradar.labels" -}}
helm.sh/chart: {{ include "jobradar.chart" . }}
app.kubernetes.io/part-of: jobradar
app.kubernetes.io/instance: {{ .Release.Name }}
app.kubernetes.io/managed-by: {{ .Release.Service }}
app.kubernetes.io/version: {{ .Chart.AppVersion | quote }}
{{- end -}}

{{/* Selector labels of one component. Call with (dict "root" $ "name" $name). */}}
{{- define "jobradar.selectorLabels" -}}
app.kubernetes.io/name: {{ .name }}
app.kubernetes.io/instance: {{ .root.Release.Name }}
{{- end -}}

{{- define "jobradar.componentLabels" -}}
{{ include "jobradar.labels" .root }}
app.kubernetes.io/name: {{ .name }}
app.kubernetes.io/component: {{ .svc.kind | default "spring-boot" }}
{{- end -}}

{{/*
Effective values of one service: defaults deep-merged under the service's own values.
Returns YAML; use with fromYaml. Call with (dict "root" $ "name" $name "values" $values).
*/}}
{{- define "jobradar.service" -}}
{{- $merged := mergeOverwrite (deepCopy .root.Values.defaults) (deepCopy .values) -}}
{{- $_ := set $merged "kind" ($merged.kind | default "spring-boot") -}}
{{- if not (hasKey $merged "database") }}{{ $_ := set $merged "database" true }}{{ end -}}
{{- if not (hasKey $merged "kafka") }}{{ $_ := set $merged "kafka" true }}{{ end -}}
{{- toYaml $merged -}}
{{- end -}}

{{/* Fully qualified image reference. */}}
{{- define "jobradar.image" -}}
{{- $g := .root.Values.global.image -}}
{{- $repo := .svc.image | default .name -}}
{{- $tag := .svc.imageTag | default $g.tag | default .root.Chart.AppVersion -}}
{{- printf "%s/%s:%s" $g.registry $repo $tag -}}
{{- end -}}

{{/* Name of the Secret a service reads all its secret keys from. */}}
{{- define "jobradar.secretName" -}}
{{- .svc.secretName | default (printf "%s-secrets" .name) -}}
{{- end -}}

{{/* Database name of a service: identity-service -> jobradar_identity, llm-gateway -> jobradar_llm_gateway. */}}
{{- define "jobradar.databaseName" -}}
{{- $base := .name | trimSuffix "-service" | replace "-" "_" -}}
{{- printf "%s%s" .root.Values.infra.postgres.databasePrefix $base -}}
{{- end -}}

