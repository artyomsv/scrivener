{{/* The host as a browser writes it: without the port if it is 443. */}}
{{- define "docvault.publicHostPort" -}}
{{ .Values.publicHost }}{{ if ne (int .Values.publicPort) 443 }}:{{ int .Values.publicPort }}{{ end }}
{{- end }}

{{/* What a Service or a Deployment selects. Call: list <root> <component> */}}
{{- define "docvault.selector" -}}
app.kubernetes.io/instance: {{ (index . 0).Release.Name }}
app.kubernetes.io/component: {{ index . 1 }}
{{- end }}

{{/*
Name and labels of an object in the first namespace. The version is not a label: a release that does
not change a pod does not restart it (part 11, section 11.4). Call: list <root> <component> <name>
*/}}
{{- define "docvault.metadata" -}}
name: {{ index . 2 }}
namespace: {{ (index . 0).Release.Name }}
labels:
  app.kubernetes.io/name: docvault
  {{- include "docvault.selector" . | nindent 2 }}
{{- end }}

{{/*
Part 09, section 14.3: the same for every pod. The group can read the files of the Secrets.
Call: the number of the group of the image.
*/}}
{{- define "docvault.podSettings" -}}
automountServiceAccountToken: false
enableServiceLinks: false
securityContext:
  runAsNonRoot: true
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
