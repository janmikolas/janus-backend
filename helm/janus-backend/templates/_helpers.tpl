{{/* Chart name. */}}
{{- define "janus-backend.name" -}}
{{- default .Chart.Name .Values.nameOverride | trunc 63 | trimSuffix "-" }}
{{- end }}

{{/* Stable, janus-prefixed resource base name. */}}
{{- define "janus-backend.fullname" -}}
{{- if .Values.fullnameOverride }}
{{- .Values.fullnameOverride | trunc 63 | trimSuffix "-" }}
{{- else }}
{{- printf "janus-%s" .Release.Name | trunc 63 | trimSuffix "-" }}
{{- end }}
{{- end }}

{{- define "janus-backend.chart" -}}
{{- printf "%s-%s" .Chart.Name .Chart.Version | replace "+" "_" | trunc 63 | trimSuffix "-" }}
{{- end }}

{{- define "janus-backend.labels" -}}
helm.sh/chart: {{ include "janus-backend.chart" . }}
app.kubernetes.io/name: {{ include "janus-backend.name" . }}
app.kubernetes.io/instance: {{ .Release.Name }}
app.kubernetes.io/version: {{ .Chart.AppVersion | quote }}
app.kubernetes.io/managed-by: {{ .Release.Service }}
app.kubernetes.io/part-of: janus
{{- end }}

{{- define "janus-backend.selectorLabels" -}}
app.kubernetes.io/name: {{ include "janus-backend.name" . }}
app.kubernetes.io/instance: {{ .Release.Name }}
app.kubernetes.io/component: backend
{{- end }}

{{- define "janus-backend.serviceAccountName" -}}
{{- if .Values.serviceAccount.create }}
{{- default (include "janus-backend.fullname" .) .Values.serviceAccount.name }}
{{- else }}
{{- default "default" .Values.serviceAccount.name }}
{{- end }}
{{- end }}

{{- define "janus-backend.postgresqlName" -}}
{{- printf "%s-postgresql" (include "janus-backend.fullname" .) | trunc 63 | trimSuffix "-" }}
{{- end }}

{{- define "janus-backend.mongodbName" -}}
{{- printf "%s-mongodb" (include "janus-backend.fullname" .) | trunc 63 | trimSuffix "-" }}
{{- end }}

{{- define "janus-backend.redisName" -}}
{{- printf "%s-redis" (include "janus-backend.fullname" .) | trunc 63 | trimSuffix "-" }}
{{- end }}

{{- define "janus-backend.otelName" -}}
{{- printf "%s-otel-collector" (include "janus-backend.fullname" .) | trunc 63 | trimSuffix "-" }}
{{- end }}
