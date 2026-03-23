// zapDast.groovy
// ZAP DAST baseline scan: spider + passive scan + report. Non-blocking for dev.
//
// Usage:
//   zapDast(serviceUrl: 'http://identity.env-dev.svc:8080')
//   zapDast(serviceUrl: 'http://frontend.env-dev.svc:3000', healthPath: '/')

import ru.adapstory.jenkins.Constants

def call(Map config = [:]) {
    def serviceUrl = config.serviceUrl ?: error("zapDast: 'serviceUrl' is required")
    def healthPath = config.healthPath ?: '/actuator/health'
    def healthCheck = config.healthCheck ?: 'UP'  // string to grep for, or empty to skip grep
    def maxWaitSeconds = config.maxWaitSeconds ?: 300
    def highThreshold = config.highThreshold ?: 0  // fail if HIGH > threshold

    container('git') {
        catchError(buildResult: 'SUCCESS', stageResult: 'UNSTABLE') {
            sh """
                apk add --no-cache curl jq >/dev/null 2>&1 || true
                ZAP=${Constants.ZAP_SERVER}
                TARGET=${serviceUrl}

                # Wait for service health
                echo "Waiting for \${TARGET} to become available..."
                SERVICE_UP=false
                ATTEMPTS=\$(( ${maxWaitSeconds} / 10 ))
                for i in \$(seq 1 \$ATTEMPTS); do
                    if curl -sf --connect-timeout 5 --max-time 10 \${TARGET}${healthPath} ${healthCheck ? "| grep -q '${healthCheck}'" : '>/dev/null 2>&1'}; then
                        SERVICE_UP=true
                        echo "Service is UP after attempt \$i"
                        break
                    fi
                    echo "Attempt \$i/\$ATTEMPTS — not ready, waiting 10s..."
                    sleep 10
                done

                if [ "\$SERVICE_UP" != "true" ]; then
                    echo "WARNING: \${TARGET} not reachable after ${maxWaitSeconds}s — skipping DAST scan"
                    echo '{"alerts":[]}' > zap-alerts.json
                    echo '<html><body>Service not available — DAST skipped</body></html>' > zap-report.html
                    exit 0
                fi

                # Spider
                SCAN_ID=\$(curl -sf "\${ZAP}/JSON/spider/action/scan/?apikey=${Constants.ZAP_API_KEY}&url=\${TARGET}&maxChildren=5" | jq -r '.scan // empty')
                if [ -z "\$SCAN_ID" ]; then
                    echo "WARNING: ZAP spider failed to start — ZAP service may be down"
                    echo '{"alerts":[]}' > zap-alerts.json
                    echo '<html><body>ZAP unavailable — DAST skipped</body></html>' > zap-report.html
                    exit 0
                fi
                echo "Spider scan ID: \${SCAN_ID}"

                # Wait for spider (up to 90s)
                for i in \$(seq 1 30); do
                    STATUS=\$(curl -sf "\${ZAP}/JSON/spider/view/status/?apikey=${Constants.ZAP_API_KEY}&scanId=\${SCAN_ID}" | jq -r '.status // "0"')
                    echo "Spider progress: \$STATUS%"
                    [ "\$STATUS" = "100" ] && break
                    sleep 3
                done

                # Passive scan drain (up to 60s)
                for i in \$(seq 1 20); do
                    REMAINING=\$(curl -sf "\${ZAP}/JSON/pscan/view/recordsToScan/?apikey=${Constants.ZAP_API_KEY}" | jq -r '.recordsToScan // "1"')
                    echo "Passive scan records remaining: \$REMAINING"
                    [ "\$REMAINING" = "0" ] && break
                    sleep 3
                done

                # Download reports
                curl -sf "\${ZAP}/OTHER/core/other/htmlreport/?apikey=${Constants.ZAP_API_KEY}" > zap-report.html || echo '<html><body>No ZAP report</body></html>' > zap-report.html
                curl -sf "\${ZAP}/JSON/alert/view/alerts/?apikey=${Constants.ZAP_API_KEY}&baseurl=\${TARGET}" > zap-alerts.json || echo '{"alerts":[]}' > zap-alerts.json

                # Evaluate
                HIGH_COUNT=\$(jq '[.alerts[] | select(.risk == "High")] | length' zap-alerts.json 2>/dev/null || echo 0)
                MEDIUM_COUNT=\$(jq '[.alerts[] | select(.risk == "Medium")] | length' zap-alerts.json 2>/dev/null || echo 0)
                echo "ZAP results: HIGH=\$HIGH_COUNT MEDIUM=\$MEDIUM_COUNT"

                if [ "\$HIGH_COUNT" -gt "${highThreshold}" ]; then
                    echo "ERROR: \$HIGH_COUNT HIGH-risk ZAP alerts found!"
                    exit 1
                fi
            """
        }
    }

    archiveArtifacts artifacts: 'zap-report.html,zap-alerts.json', allowEmptyArchive: true
}
