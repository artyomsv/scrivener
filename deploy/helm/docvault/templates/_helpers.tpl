{{/* The host as a browser writes it: without the port if it is 443. */}}
{{- define "docvault.publicHostPort" -}}
{{ .Values.publicHost }}{{ if ne (int .Values.publicPort) 443 }}:{{ int .Values.publicPort }}{{ end }}
{{- end }}

{{/* The address of Keycloak: login.url without the realm. */}}
{{- define "docvault.loginOrigin" -}}
{{ regexReplaceAll "/realms/.*$" .Values.login.url "" }}
{{- end }}

{{- define "docvault.loginPort" -}}
{{ include "docvault.urlPort" (include "docvault.loginOrigin" .) }}
{{- end }}

{{/* The port of an https address without a path. Call: the address */}}
{{- define "docvault.urlPort" -}}
{{ regexFind "[0-9]+$" (regexFind ":[0-9]+$" .) | default "443" }}
{{- end }}

{{/* What a Service or a Deployment selects. Call: list <root> <component> */}}
{{- define "docvault.selector" -}}
app.kubernetes.io/instance: {{ (index . 0).Release.Name }}
app.kubernetes.io/component: {{ index . 1 }}
{{- end }}

{{/*
Name and labels of an object. The version is not a label: a release that does not change a pod does not
restart it (part 11, section 11.4). Without the last word it is in the first namespace.
Call: list <root> <component> <name> ["-data"]
*/}}
{{- define "docvault.metadata" -}}
name: {{ index . 2 }}
namespace: {{ (index . 0).Release.Name }}{{ if gt (len .) 3 }}{{ index . 3 }}{{ end }}
labels:
  app.kubernetes.io/name: docvault
  {{- include "docvault.selector" . | nindent 2 }}
{{- end }}

{{/*
Part 09, section 14.3: the same for every pod. The group can read the files of the Secrets.
Call: the number of the user of the image. Its group has the same number.
*/}}
{{- define "docvault.podSettings" -}}
automountServiceAccountToken: false
enableServiceLinks: false
securityContext:
  runAsNonRoot: true
  runAsUser: {{ . }}
  runAsGroup: {{ . }}
  fsGroup: {{ . }}
  seccompProfile:
    type: RuntimeDefault
{{- end }}

{{/* The same for every container. */}}
{{- define "docvault.containerSettings" -}}
securityContext:
  allowPrivilegeEscalation: false
  readOnlyRootFilesystem: true
  capabilities:
    drop: [ALL]
{{- end }}

{{/* The folder in memory of every pod */}}
{{- define "docvault.tmp" -}}
- name: tmp
  emptyDir:
    medium: Memory
    sizeLimit: 64Mi
{{- end }}

{{/* Memory: request = limit. Call: the size */}}
{{- define "docvault.memory" -}}
resources:
  requests:
    memory: {{ . }}
  limits:
    memory: {{ . }}
{{- end }}

{{/* One file of a projected volume. Call: list <name of the Secret> <key> <name of the file> */}}
{{- define "docvault.secretFile" -}}
- secret:
    name: {{ index . 0 }}
    items:
      - key: {{ index . 1 }}
        path: {{ index . 2 }}
{{- end }}

{{/*
The secret files of a bundled service. All are in one Secret with the names of deploy/local/secrets, and
each pod gets only its own. Call: list <root> <name>...
*/}}
{{- define "docvault.bundledSecrets" -}}
- name: secrets
  secret:
    secretName: {{ (index . 0).Values.secrets.bundled }}
    defaultMode: 0440
    items:
      {{- range rest . }}
      - key: {{ . }}
        path: {{ . }}
      {{- end }}
{{- end }}
