{{/* A value for an HTML attribute inside an nginx single-quoted string: HTML-escaped, then ' and \ escaped. */}}
{{- define "brand.html" -}}
{{- . | replace "&" "&amp;" | replace "\"" "&quot;" | replace "<" "&lt;" | replace ">" "&gt;" | replace "\\" "\\\\" | replace "'" "\\'" -}}
{{- end -}}
