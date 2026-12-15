// Generates the Grafana dashboards of deploy/monitoring. Usage (from the repository root):
//   node deploy/monitoring/grafana/generate-dashboards.js deploy/monitoring/grafana/provisioning/dashboards
const fs = require('fs');
const path = require('path');

const out = process.argv[2];
if (!out) throw new Error('missing output dir');

const PROM = { type: 'prometheus', uid: 'prometheus' };
const LOKI = { type: 'loki', uid: 'loki' };
const CW = { type: 'cloudwatch', uid: 'cloudwatch' };

let nextId = 1;
let cursor = { x: 0, y: 0, rowH: 0 };

function place(w, h) {
  if (cursor.x + w > 24) {
    cursor = { x: 0, y: cursor.y + cursor.rowH, rowH: 0 };
  }
  const pos = { x: cursor.x, y: cursor.y, w, h };
  cursor.x += w;
  cursor.rowH = Math.max(cursor.rowH, h);
  return pos;
}

function row(title) {
  cursor = { x: 0, y: cursor.y + cursor.rowH, rowH: 0 };
  const p = { id: nextId++, type: 'row', title, collapsed: false, gridPos: place(24, 1), panels: [] };
  cursor = { x: 0, y: cursor.y + 1, rowH: 0 };
  return p;
}

function promTargets(targets) {
  return targets.map(([expr, legend], i) => ({
    refId: String.fromCharCode(65 + i),
    datasource: PROM,
    expr,
    legendFormat: legend || '__auto',
    range: true,
  }));
}

function stat(title, expr, { w = 6, h = 4, unit = 'none', thresholds, description, decimals } = {}) {
  return {
    id: nextId++,
    type: 'stat',
    title,
    description,
    datasource: PROM,
    gridPos: place(w, h),
    targets: promTargets([[expr, '']]),
    fieldConfig: {
      defaults: {
        unit,
        decimals,
        color: { mode: 'thresholds' },
        thresholds: thresholds || {
          mode: 'absolute',
          steps: [{ color: 'green', value: null }],
        },
      },
      overrides: [],
    },
    options: { reduceOptions: { calcs: ['lastNotNull'], fields: '', values: false }, colorMode: 'background', graphMode: 'none', textMode: 'auto' },
  };
}

function ts(title, targets, { w = 12, h = 8, unit = 'none', description, stack = false, max, min } = {}) {
  return {
    id: nextId++,
    type: 'timeseries',
    title,
    description,
    datasource: PROM,
    gridPos: place(w, h),
    targets: promTargets(targets),
    fieldConfig: {
      defaults: {
        unit,
        max,
        min,
        custom: {
          drawStyle: 'line',
          lineWidth: 1,
          fillOpacity: stack ? 30 : 10,
          showPoints: 'never',
          spanNulls: true,
          stacking: { mode: stack ? 'normal' : 'none', group: 'A' },
        },
      },
      overrides: [],
    },
    options: { legend: { displayMode: 'table', placement: 'bottom', calcs: ['lastNotNull', 'max'] }, tooltip: { mode: 'multi', sort: 'desc' } },
  };
}

function table(title, expr, { w = 24, h = 8, description } = {}) {
  return {
    id: nextId++,
    type: 'table',
    title,
    description,
    datasource: PROM,
    gridPos: place(w, h),
    targets: [{ refId: 'A', datasource: PROM, expr, format: 'table', instant: true }],
    transformations: [{ id: 'organize', options: { excludeByName: { Time: true } } }],
    fieldConfig: { defaults: {}, overrides: [] },
    options: { showHeader: true },
  };
}

function logs(title, expr, { w = 24, h = 12 } = {}) {
  return {
    id: nextId++,
    type: 'logs',
    title,
    datasource: LOKI,
    gridPos: place(w, h),
    targets: [{ refId: 'A', datasource: LOKI, expr, queryType: 'range' }],
    options: { showTime: true, wrapLogMessage: true, sortOrder: 'Descending', enableLogDetails: true, dedupStrategy: 'none' },
  };
}

function lokiTs(title, targets, { w = 12, h = 8, unit = 'none', stack = true } = {}) {
  const p = ts(title, [], { w, h, unit, stack });
  p.datasource = LOKI;
  p.targets = targets.map(([expr, legend], i) => ({ refId: String.fromCharCode(65 + i), datasource: LOKI, expr, legendFormat: legend, queryType: 'range' }));
  p.fieldConfig.defaults.custom.drawStyle = 'bars';
  return p;
}

function cw(title, namespace, metrics, { w = 12, h = 8, unit = 'none', statistic = 'Average', dimensions = {}, description } = {}) {
  const p = ts(title, [], { w, h, unit, description });
  p.datasource = CW;
  p.targets = metrics.map(([metricName, stat, label], i) => ({
    refId: String.fromCharCode(65 + i),
    datasource: CW,
    queryMode: 'Metrics',
    metricQueryType: 0,
    metricEditorMode: 0,
    namespace,
    metricName,
    dimensions,
    matchExact: false,
    statistic: stat || statistic,
    period: '',
    region: 'default',
    id: '',
    expression: '',
    label: label || '',
  }));
  return p;
}

function queryVar(name, label, query, { multi = true, includeAll = true, ds = PROM } = {}) {
  return {
    name,
    label,
    type: 'query',
    datasource: ds,
    definition: query,
    query: ds === PROM ? { query, refId: 'PrometheusVariableQueryEditor-VariableQuery', qryType: 1 } : query,
    refresh: 2,
    multi,
    includeAll,
    allValue: '.*',
    current: includeAll ? { selected: true, text: ['All'], value: ['$__all'] } : {},
    sort: 1,
  };
}

function dashboard(uid, title, description, tags, panels, variables = [], { refresh = '30s', from = 'now-3h' } = {}) {
  return {
    uid,
    title,
    description,
    tags,
    editable: true,
    graphTooltip: 1,
    refresh,
    schemaVersion: 41,
    time: { from, to: 'now' },
    timezone: 'browser',
    templating: { list: variables },
    annotations: { list: [{ builtIn: 1, datasource: { type: 'grafana', uid: '-- Grafana --' }, enable: true, hide: true, iconColor: 'rgba(0, 211, 255, 1)', name: 'Annotations & Alerts', type: 'dashboard' }] },
    links: [{ title: 'ET Sales', type: 'dashboards', tags: ['et-sales'], asDropdown: true, includeVars: false, keepTime: true }],
    panels,
  };
}

function reset() {
  nextId = 1;
  cursor = { x: 0, y: 0, rowH: 0 };
}

const red = (v) => ({ mode: 'absolute', steps: [{ color: 'green', value: null }, { color: 'red', value: v }] });
const okIfAtLeast = (v) => ({ mode: 'absolute', steps: [{ color: 'red', value: null }, { color: 'green', value: v }] });
const pct = (warn, crit) => ({ mode: 'absolute', steps: [{ color: 'green', value: null }, { color: 'orange', value: warn }, { color: 'red', value: crit }] });

const dashboards = {};

// ---------------------------------------------------------------------------
// 1. Overview
// ---------------------------------------------------------------------------
reset();
dashboards['overview.json'] = dashboard('et-overview', 'ET Sales · Resumen', 'Estado general de la plataforma: EKS, microservicios, Kafka y EC2.', ['et-sales'], [
  row('Disponibilidad'),
  stat('Nodos EKS Ready', 'sum(kube_node_status_condition{condition="Ready",status="true"})', { w: 4, thresholds: okIfAtLeast(2), description: 'Nodos del cluster en estado Ready (esperado: 2).' }),
  stat('Microservicios UP (de 4)', 'count(up{job="kubernetes-pods",namespace="et-sales"} == 1) or vector(0)', { w: 4, thresholds: okIfAtLeast(4) }),
  stat('Brokers Kafka UP (de 2)', 'sum(up{job="kafka-brokers"}) or vector(0)', { w: 4, thresholds: okIfAtLeast(2) }),
  stat('ZooKeeper UP', 'sum(up{job="zookeeper"}) or vector(0)', { w: 4, thresholds: okIfAtLeast(1) }),
  stat('EC2 con node-exporter UP (de 3)', 'sum(up{job="node-exporter"}) or vector(0)', { w: 4, thresholds: okIfAtLeast(3) }),
  stat('Pods no Running/Succeeded', 'sum(kube_pod_status_phase{phase=~"Pending|Failed|Unknown"}) or vector(0)', { w: 4, thresholds: red(1) }),
  row('Tráfico y errores'),
  stat('Peticiones HTTP/s (BFF)', 'sum(rate(http_server_requests_seconds_count{application="Administrador",uri!~"/actuator.*"}[5m])) or vector(0)', { w: 6, unit: 'reqps', decimals: 2 }),
  stat('Errores 5xx (5 min)', 'sum(increase(http_server_requests_seconds_count{namespace="et-sales",status=~"5.."}[5m])) or vector(0)', { w: 6, thresholds: red(1) }),
  stat('Reinicios de contenedores (1 h)', 'sum(increase(kube_pod_container_status_restarts_total{namespace="et-sales"}[1h])) or vector(0)', { w: 6, thresholds: red(1) }),
  stat('Particiones subreplicadas', 'sum(kafka_server_ReplicaManager_Value{name="UnderReplicatedPartitions"}) or vector(0)', { w: 6, thresholds: red(1) }),
  ts('Peticiones HTTP/s por servicio', [['sum by (application) (rate(http_server_requests_seconds_count{namespace="et-sales",uri!~"/actuator.*"}[5m]))', '{{application}}']], { unit: 'reqps' }),
  ts('Latencia p95 por servicio', [['histogram_quantile(0.95, sum by (application, le) (rate(http_server_requests_seconds_bucket{namespace="et-sales",uri!~"/actuator.*"}[5m])))', '{{application}}']], { unit: 's' }),
  ts('CPU de nodos (EKS y EC2) %', [
    ['100 - avg by (node) (rate(node_cpu_seconds_total{mode="idle"}[5m])) * 100', '{{node}}'],
  ], { unit: 'percent', max: 100, min: 0 }),
  ts('Memoria usada de nodos (EKS y EC2) %', [
    ['100 * (1 - node_memory_MemAvailable_bytes / node_memory_MemTotal_bytes)', '{{node}}'],
  ], { unit: 'percent', max: 100, min: 0 }),
  row('Logs con error'),
  lokiTs('Líneas ERROR por app (EKS)', [['sum by (app) (count_over_time({source="eks", level="ERROR"}[1m]))', '{{app}}']], { w: 24 }),
]);

// ---------------------------------------------------------------------------
// 2. EKS cluster
// ---------------------------------------------------------------------------
reset();
dashboards['eks-cluster.json'] = dashboard('et-eks-cluster', 'ET Sales · Cluster EKS', 'Nodos, pods y contenedores del cluster EKS (kube-state-metrics, cAdvisor y node-exporter).', ['et-sales', 'eks'], [
  row('Cluster'),
  stat('Nodos Ready', 'sum(kube_node_status_condition{condition="Ready",status="true"})', { w: 4, thresholds: okIfAtLeast(2) }),
  stat('Pods Running', 'sum(kube_pod_status_phase{namespace=~"$namespace",phase="Running"})', { w: 4 }),
  stat('Pods Pending/Failed', 'sum(kube_pod_status_phase{namespace=~"$namespace",phase=~"Pending|Failed|Unknown"}) or vector(0)', { w: 4, thresholds: red(1) }),
  stat('Deployments sin réplicas disponibles', 'count(kube_deployment_status_replicas_available{namespace=~"$namespace"} < kube_deployment_spec_replicas{namespace=~"$namespace"}) or vector(0)', { w: 4, thresholds: red(1) }),
  stat('Reinicios (1 h)', 'sum(increase(kube_pod_container_status_restarts_total{namespace=~"$namespace"}[1h])) or vector(0)', { w: 4, thresholds: red(1) }),
  stat('Contenedores OOMKilled', 'sum(kube_pod_container_status_last_terminated_reason{namespace=~"$namespace",reason="OOMKilled"}) or vector(0)', { w: 4, thresholds: red(1) }),
  row('Nodos'),
  ts('CPU por nodo %', [['100 - avg by (node) (rate(node_cpu_seconds_total{job="kubernetes-pods",mode="idle"}[5m])) * 100', '{{node}}']], { unit: 'percent', max: 100, min: 0, w: 8 }),
  ts('Memoria usada por nodo %', [['100 * (1 - node_memory_MemAvailable_bytes{job="kubernetes-pods"} / node_memory_MemTotal_bytes{job="kubernetes-pods"})', '{{node}}']], { unit: 'percent', max: 100, min: 0, w: 8 }),
  ts('Disco raíz usado por nodo %', [['100 - 100 * node_filesystem_avail_bytes{job="kubernetes-pods",mountpoint="/"} / node_filesystem_size_bytes{job="kubernetes-pods",mountpoint="/"}', '{{node}}']], { unit: 'percent', max: 100, min: 0, w: 8 }),
  ts('Red por nodo (bytes/s)', [
    ['sum by (node) (rate(node_network_receive_bytes_total{job="kubernetes-pods",device!~"lo|veth.*|eni.*"}[5m]))', '{{node}} rx'],
    ['-sum by (node) (rate(node_network_transmit_bytes_total{job="kubernetes-pods",device!~"lo|veth.*|eni.*"}[5m]))', '{{node}} tx'],
  ], { unit: 'Bps' }),
  ts('Pods por nodo', [['count by (node) (kube_pod_info)', '{{node}}']]),
  ts('Requests de CPU asignados vs capacidad del nodo', [
    ['sum by (node) (kube_pod_container_resource_requests{resource="cpu"})', '{{node}} requests'],
    ['sum by (node) (kube_node_status_allocatable{resource="cpu"})', '{{node}} allocatable'],
  ], { unit: 'short' }),
  ts('Requests de memoria asignados vs capacidad del nodo', [
    ['sum by (node) (kube_pod_container_resource_requests{resource="memory"})', '{{node}} requests'],
    ['sum by (node) (kube_node_status_allocatable{resource="memory"})', '{{node}} allocatable'],
  ], { unit: 'bytes' }),
  row('Pods y contenedores'),
  ts('CPU por pod (cores)', [['sum by (namespace, pod) (rate(container_cpu_usage_seconds_total{namespace=~"$namespace"}[5m]))', '{{namespace}}/{{pod}}']], { unit: 'short' }),
  ts('Memoria working set por pod', [['sum by (namespace, pod) (container_memory_working_set_bytes{namespace=~"$namespace"})', '{{namespace}}/{{pod}}']], { unit: 'bytes' }),
  ts('Memoria vs límite por contenedor %', [['100 * sum by (namespace, pod, container) (container_memory_working_set_bytes{namespace=~"$namespace"}) / sum by (namespace, pod, container) (kube_pod_container_resource_limits{namespace=~"$namespace",resource="memory"})', '{{pod}}/{{container}}']], { unit: 'percent' }),
  ts('CPU throttling por contenedor', [['sum by (namespace, pod, container) (rate(container_cpu_cfs_throttled_periods_total{namespace=~"$namespace"}[5m])) / sum by (namespace, pod, container) (rate(container_cpu_cfs_periods_total{namespace=~"$namespace"}[5m]))', '{{pod}}/{{container}}']], { unit: 'percentunit' }),
  ts('Reinicios de contenedores', [['sum by (namespace, pod) (increase(kube_pod_container_status_restarts_total{namespace=~"$namespace"}[15m]))', '{{namespace}}/{{pod}}']]),
  ts('Red por pod (bytes/s recibidos)', [['sum by (namespace, pod) (rate(container_network_receive_bytes_total{namespace=~"$namespace"}[5m]))', '{{namespace}}/{{pod}}']], { unit: 'Bps' }),
  table('Pods: estado, nodo y reinicios', 'sum by (namespace, pod, node) (kube_pod_info{namespace=~"$namespace"}) * on (namespace, pod) group_left (phase) (kube_pod_status_phase{namespace=~"$namespace"} == 1)'),
  row('Logs'),
  logs('Logs de pods', '{source="eks", namespace=~"$namespace"}'),
], [queryVar('namespace', 'Namespace', 'label_values(kube_pod_info, namespace)')]);

// ---------------------------------------------------------------------------
// 3. Microservices
// ---------------------------------------------------------------------------
reset();
const appSel = 'namespace="et-sales",application=~"$application"';
dashboards['microservices.json'] = dashboard('et-microservices', 'ET Sales · Microservicios', 'Administrador (BFF), Venta (CRUD), SaleValidator y SaleProcessor: HTTP, JVM, base de datos, Kafka y logs (Micrometer + Loki).', ['et-sales', 'microservices'], [
  row('Disponibilidad'),
  stat('Instancias UP', `count(up{job="kubernetes-pods",namespace="et-sales"} == 1) or vector(0)`, { w: 6, thresholds: okIfAtLeast(4) }),
  stat('Peticiones/s', `sum(rate(http_server_requests_seconds_count{${appSel},uri!~"/actuator.*"}[5m])) or vector(0)`, { w: 6, unit: 'reqps', decimals: 2 }),
  stat('Tasa de error 5xx', `(sum(rate(http_server_requests_seconds_count{${appSel},status=~"5.."}[5m])) or vector(0)) / clamp_min(sum(rate(http_server_requests_seconds_count{${appSel}}[5m])), 1e-9)`, { w: 6, unit: 'percentunit', thresholds: pct(0.01, 0.05) }),
  stat('Latencia p95', `histogram_quantile(0.95, sum by (le) (rate(http_server_requests_seconds_bucket{${appSel},uri!~"/actuator.*"}[5m])))`, { w: 6, unit: 's', thresholds: pct(0.5, 1) }),
  row('HTTP'),
  ts('Peticiones/s por endpoint', [[`sum by (application, method, uri) (rate(http_server_requests_seconds_count{${appSel},uri!~"/actuator.*"}[5m]))`, '{{application}} {{method}} {{uri}}']], { unit: 'reqps' }),
  ts('Respuestas por código de estado', [[`sum by (application, status) (rate(http_server_requests_seconds_count{${appSel},uri!~"/actuator.*"}[5m]))`, '{{application}} {{status}}']], { unit: 'reqps', stack: true }),
  ts('Latencia p50 / p95 / p99', [
    [`histogram_quantile(0.50, sum by (application, le) (rate(http_server_requests_seconds_bucket{${appSel},uri!~"/actuator.*"}[5m])))`, '{{application}} p50'],
    [`histogram_quantile(0.95, sum by (application, le) (rate(http_server_requests_seconds_bucket{${appSel},uri!~"/actuator.*"}[5m])))`, '{{application}} p95'],
    [`histogram_quantile(0.99, sum by (application, le) (rate(http_server_requests_seconds_bucket{${appSel},uri!~"/actuator.*"}[5m])))`, '{{application}} p99'],
  ], { unit: 's' }),
  ts('Llamadas HTTP salientes (BFF → CRUD)', [['sum by (application, uri, status) (rate(http_client_requests_seconds_count{namespace="et-sales"}[5m]))', '{{application}} {{uri}} {{status}}']], { unit: 'reqps' }),
  row('JVM'),
  ts('Heap usado', [[`sum by (application) (jvm_memory_used_bytes{${appSel},area="heap"})`, '{{application}} usado'], [`sum by (application) (jvm_memory_max_bytes{${appSel},area="heap"})`, '{{application}} máximo']], { unit: 'bytes', w: 8 }),
  ts('CPU del proceso', [[`process_cpu_usage{${appSel}}`, '{{application}}']], { unit: 'percentunit', w: 8 }),
  ts('Threads vivos', [[`jvm_threads_live_threads{${appSel}}`, '{{application}}']], { w: 8 }),
  ts('Pausas de GC (s/s)', [[`sum by (application) (rate(jvm_gc_pause_seconds_sum{${appSel}}[5m]))`, '{{application}}']], { unit: 's', w: 12 }),
  ts('Tiempo desde el arranque', [[`process_uptime_seconds{${appSel}}`, '{{application}}']], { unit: 's', w: 12 }),
  row('Base de datos (Venta → RDS)'),
  ts('Conexiones HikariCP', [
    ['hikaricp_connections_active{namespace="et-sales"}', '{{application}} activas'],
    ['hikaricp_connections_idle{namespace="et-sales"}', '{{application}} ociosas'],
    ['hikaricp_connections_pending{namespace="et-sales"}', '{{application}} en espera'],
  ], { w: 12 }),
  ts('Tiempo de obtención de conexión', [['rate(hikaricp_connections_acquire_seconds_sum{namespace="et-sales"}[5m]) / rate(hikaricp_connections_acquire_seconds_count{namespace="et-sales"}[5m])', '{{application}}']], { unit: 's', w: 12 }),
  row('Kafka (clientes)'),
  ts('Mensajes procesados por @KafkaListener', [[`sum by (application, name, result) (rate(spring_kafka_listener_seconds_count{${appSel}}[5m]))`, '{{application}} {{name}} {{result}}']], { unit: 'ops' }),
  ts('Envíos con KafkaTemplate', [[`sum by (application, name, result) (rate(spring_kafka_template_seconds_count{${appSel}}[5m]))`, '{{application}} {{result}}']], { unit: 'ops' }),
  ts('Lag máximo de consumidores', [[`max by (application, client_id) (kafka_consumer_fetch_manager_records_lag_max{${appSel}})`, '{{application}} {{client_id}}']]),
  ts('Registros enviados por productor', [[`sum by (application) (rate(kafka_producer_record_send_total{${appSel}}[5m]))`, '{{application}} enviados'], [`sum by (application) (rate(kafka_producer_record_error_total{${appSel}}[5m]))`, '{{application}} errores']], { unit: 'ops' }),
  ts('Kafka Streams: registros procesados (SaleProcessor)', [['sum by (application) (rate(kafka_stream_thread_process_total{namespace="et-sales"}[5m]))', '{{application}}']], { unit: 'ops' }),
  ts('Kafka Streams: latencia de proceso (SaleProcessor)', [['max by (application) (kafka_stream_thread_process_latency_avg{namespace="et-sales"})', '{{application}} promedio']], { unit: 'ms' }),
  row('Confiabilidad (reintentos, DLQ y eventos tardíos)'),
  ts('Eventos tardíos fuera de la gracia → ventas-raw-dlq', [['sum by (storeId) (increase(sales_late_events_dropped_total{namespace="et-sales"}[5m]))', '{{storeId}}']], { w: 8, description: 'Ventas PROCESSED cuyo eventTime llegó después de ventana + gracia (15 s): quedan fuera de ventas-agregadas y se informan en ventas-raw-dlq con LATE_EVENT_BEYOND_GRACE.' }),
  ts('Kafka Streams: registros descartados', [['sum by (application) (rate(kafka_stream_task_dropped_records_total{namespace="et-sales"}[5m]))', '{{application}}']], { unit: 'ops', w: 8, description: 'Debe quedar en 0: los eventos tardíos se desvían a la DLQ antes de la agregación.' }),
  ts('Outbox: intentos de publicación fallidos', [['sum by (topic) (increase(outbox_publish_failures_total{namespace="et-sales"}[5m]))', '{{topic}}']], { w: 8, description: 'Venta reintenta con backoff exponencial (2 s → 5 min) sin abandonar el evento.' }),
  row('Logs'),
  lokiTs('Líneas por nivel', [['sum by (level) (count_over_time({source="eks", namespace="et-sales", app=~"$app"}[1m]))', '{{level}}']], { w: 24 }),
  logs('Logs de los microservicios', '{source="eks", namespace="et-sales", app=~"$app"} |~ "$search"'),
], [
  queryVar('application', 'Servicio', 'label_values(jvm_info{namespace="et-sales"}, application)'),
  queryVar('app', 'App (logs)', 'label_values(kube_pod_labels{namespace="et-sales"}, label_app)'),
  { name: 'search', label: 'Buscar en logs', type: 'textbox', query: '', current: { text: '', value: '' } },
]);

// ---------------------------------------------------------------------------
// 4. Kafka and ZooKeeper (EC2)
// ---------------------------------------------------------------------------
reset();
dashboards['kafka.json'] = dashboard('et-kafka', 'ET Sales · Kafka y ZooKeeper', 'Brokers (ec2-broker-1 y ec2-broker-2, subredes privadas) y ZooKeeper (ec2-zookeeper) vía JMX exporter.', ['et-sales', 'kafka'], [
  row('Disponibilidad'),
  stat('Brokers UP (de 2)', 'sum(up{job="kafka-brokers"}) or vector(0)', { w: 4, thresholds: okIfAtLeast(2) }),
  stat('ZooKeeper UP', 'sum(up{job="zookeeper"}) or vector(0)', { w: 4, thresholds: okIfAtLeast(1) }),
  stat('Controlador activo', 'sum(kafka_controller_KafkaController_Value{name="ActiveControllerCount"}) or vector(0)', { w: 4, thresholds: okIfAtLeast(1), description: 'Debe ser exactamente 1 en el cluster.' }),
  stat('Particiones subreplicadas', 'sum(kafka_server_ReplicaManager_Value{name="UnderReplicatedPartitions"}) or vector(0)', { w: 4, thresholds: red(1) }),
  stat('Particiones offline', 'sum(kafka_controller_KafkaController_Value{name="OfflinePartitionsCount"}) or vector(0)', { w: 4, thresholds: red(1) }),
  stat('Directorios de log offline', 'sum(kafka_log_LogManager_Value{name="OfflineLogDirectoryCount"}) or vector(0)', { w: 4, thresholds: red(1) }),
  row('Tráfico'),
  ts('Mensajes entrantes/s por broker (1 min)', [['kafka_server_BrokerTopicMetrics_OneMinuteRate{name="MessagesInPerSec",topic=""}', '{{broker}}']], { unit: 'ops' }),
  ts('Mensajes entrantes/s por topic (1 min)', [['sum by (topic) (kafka_server_BrokerTopicMetrics_OneMinuteRate{name="MessagesInPerSec",topic!=""})', '{{topic}}']], { unit: 'ops' }),
  ts('Bytes entrantes/salientes por broker', [
    ['kafka_server_BrokerTopicMetrics_OneMinuteRate{name="BytesInPerSec",topic=""}', '{{broker}} in'],
    ['kafka_server_BrokerTopicMetrics_OneMinuteRate{name="BytesOutPerSec",topic=""}', '{{broker}} out'],
  ], { unit: 'Bps' }),
  ts('Peticiones fallidas (produce/fetch)', [
    ['kafka_server_BrokerTopicMetrics_OneMinuteRate{name="FailedProduceRequestsPerSec",topic=""}', '{{broker}} produce'],
    ['kafka_server_BrokerTopicMetrics_OneMinuteRate{name="FailedFetchRequestsPerSec",topic=""}', '{{broker}} fetch'],
  ], { unit: 'ops' }),
  row('Réplicas y particiones'),
  ts('Particiones y líderes por broker', [
    ['kafka_server_ReplicaManager_Value{name="PartitionCount"}', '{{broker}} particiones'],
    ['kafka_server_ReplicaManager_Value{name="LeaderCount"}', '{{broker}} líderes'],
  ]),
  ts('Subreplicadas / bajo min ISR', [['kafka_server_ReplicaManager_Value{name=~"UnderReplicatedPartitions|UnderMinIsrPartitionCount"}', '{{broker}} {{name}}']]),
  row('JVM de brokers y ZooKeeper'),
  ts('Heap usado %', [['100 * java_lang_Memory_HeapMemoryUsage_used{job=~"kafka-brokers|zookeeper"} / java_lang_Memory_HeapMemoryUsage_max{job=~"kafka-brokers|zookeeper"}', '{{job}} {{node}}']], { unit: 'percent', max: 100, min: 0 }),
  ts('Threads activos', [['java_lang_Threading_ThreadCount{job=~"kafka-brokers|zookeeper"}', '{{job}} {{node}}']]),
  row('ZooKeeper'),
  ts('Conexiones y solicitudes pendientes', [
    ['org_apache_ZooKeeperService_StandaloneServer_port2181_NumAliveConnections', 'conexiones'],
    ['org_apache_ZooKeeperService_StandaloneServer_port2181_OutstandingRequests', 'pendientes'],
  ], { w: 8 }),
  ts('Latencia media (máxima por conexión)', [['max(org_apache_ZooKeeperService_StandaloneServer_port2181_AvgLatency)', 'latencia']], { unit: 'ms', w: 8 }),
  ts('Paquetes/s', [
    ['rate(org_apache_ZooKeeperService_StandaloneServer_port2181_PacketsReceived[5m])', 'recibidos'],
    ['rate(org_apache_ZooKeeperService_StandaloneServer_port2181_PacketsSent[5m])', 'enviados'],
  ], { unit: 'pps', w: 8 }),
  row('Logs'),
  logs('Logs de Kafka, ZooKeeper y Kafka UI', '{source="ec2", node=~"ec2-zookeeper|ec2-broker-1|ec2-broker-2"}'),
]);

// ---------------------------------------------------------------------------
// 5. EC2 infrastructure
// ---------------------------------------------------------------------------
reset();
const ec2 = 'job="node-exporter",node=~"$node"';
dashboards['ec2-infra.json'] = dashboard('et-ec2-infra', 'ET Sales · Infraestructura EC2', 'ec2-zookeeper, ec2-broker-1, ec2-broker-2 y ec2-monitoring (node-exporter, Alloy y logs de Docker).', ['et-sales', 'ec2'], [
  row('Estado actual'),
  stat('EC2 con node-exporter UP (de 3)', 'sum(up{job="node-exporter"}) or vector(0)', { w: 6, thresholds: okIfAtLeast(3) }),
  stat('CPU máxima %', `max(100 - avg by (node) (rate(node_cpu_seconds_total{${ec2},mode="idle"}[5m])) * 100)`, { w: 6, unit: 'percent', thresholds: pct(70, 90) }),
  stat('RAM máxima %', `max(100 * (1 - node_memory_MemAvailable_bytes{${ec2}} / node_memory_MemTotal_bytes{${ec2}}))`, { w: 6, unit: 'percent', thresholds: pct(75, 90) }),
  stat('Disco / máximo %', `max(100 - 100 * node_filesystem_avail_bytes{${ec2},mountpoint="/"} / node_filesystem_size_bytes{${ec2},mountpoint="/"})`, { w: 6, unit: 'percent', thresholds: pct(75, 90) }),
  row('Recursos'),
  ts('CPU %', [[`100 - avg by (node) (rate(node_cpu_seconds_total{${ec2},mode="idle"}[5m])) * 100`, '{{node}}']], { unit: 'percent', max: 100, min: 0 }),
  ts('Load average (1 min)', [[`node_load1{${ec2}}`, '{{node}}']]),
  ts('RAM usada %', [[`100 * (1 - node_memory_MemAvailable_bytes{${ec2}} / node_memory_MemTotal_bytes{${ec2}})`, '{{node}}']], { unit: 'percent', max: 100, min: 0 }),
  ts('Disco / usado %', [[`100 - 100 * node_filesystem_avail_bytes{${ec2},mountpoint="/"} / node_filesystem_size_bytes{${ec2},mountpoint="/"}`, '{{node}}']], { unit: 'percent', max: 100, min: 0 }),
  ts('Disco I/O (bytes/s)', [
    [`sum by (node) (rate(node_disk_read_bytes_total{${ec2}}[5m]))`, '{{node}} lectura'],
    [`sum by (node) (rate(node_disk_written_bytes_total{${ec2}}[5m]))`, '{{node}} escritura'],
  ], { unit: 'Bps' }),
  ts('Red (bytes/s)', [
    [`sum by (node) (rate(node_network_receive_bytes_total{${ec2},device!~"lo|docker.*|veth.*|br-.*"}[5m]))`, '{{node}} rx'],
    [`-sum by (node) (rate(node_network_transmit_bytes_total{${ec2},device!~"lo|docker.*|veth.*|br-.*"}[5m]))`, '{{node}} tx'],
  ], { unit: 'Bps' }),
  row('Logs'),
  lokiTs('Líneas de log por contenedor', [['sum by (node, container) (count_over_time({source="ec2", node=~"$node"}[1m]))', '{{node}}/{{container}}']], { w: 24 }),
  logs('Logs de contenedores Docker', '{source="ec2", node=~"$node"}'),
], [queryVar('node', 'EC2', 'label_values(up{job="node-exporter"}, node)')]);

// ---------------------------------------------------------------------------
// 6. AWS managed services (CloudWatch)
// ---------------------------------------------------------------------------
reset();
dashboards['aws-managed.json'] = dashboard('et-aws-managed', 'ET Sales · Servicios AWS (CloudWatch)', 'RDS PostgreSQL, ALB interno, API Gateway, NAT Gateway, CloudFront y EC2/EKS desde CloudWatch (credenciales de LabInstanceProfile).', ['et-sales', 'aws'], [
  row('RDS PostgreSQL'),
  cw('RDS: CPU %', 'AWS/RDS', [['CPUUtilization']], { unit: 'percent', w: 8 }),
  cw('RDS: conexiones', 'AWS/RDS', [['DatabaseConnections']], { w: 8 }),
  cw('RDS: almacenamiento libre', 'AWS/RDS', [['FreeStorageSpace', 'Minimum']], { unit: 'bytes', w: 8 }),
  cw('RDS: memoria libre', 'AWS/RDS', [['FreeableMemory', 'Minimum']], { unit: 'bytes', w: 8 }),
  cw('RDS: latencia lectura/escritura', 'AWS/RDS', [['ReadLatency', 'Average', 'lectura'], ['WriteLatency', 'Average', 'escritura']], { unit: 's', w: 8 }),
  cw('RDS: IOPS', 'AWS/RDS', [['ReadIOPS', 'Average', 'lectura'], ['WriteIOPS', 'Average', 'escritura']], { unit: 'iops', w: 8 }),
  row('ALB interno'),
  cw('ALB: peticiones', 'AWS/ApplicationELB', [['RequestCount', 'Sum']], { w: 8 }),
  cw('ALB: errores 4xx/5xx', 'AWS/ApplicationELB', [['HTTPCode_Target_4XX_Count', 'Sum', 'target 4xx'], ['HTTPCode_Target_5XX_Count', 'Sum', 'target 5xx'], ['HTTPCode_ELB_5XX_Count', 'Sum', 'ALB 5xx']], { w: 8 }),
  cw('ALB: tiempo de respuesta del target', 'AWS/ApplicationELB', [['TargetResponseTime', 'Average', 'promedio'], ['TargetResponseTime', 'p95', 'p95']], { unit: 's', w: 8 }),
  cw('ALB: targets sanos / no sanos', 'AWS/ApplicationELB', [['HealthyHostCount', 'Minimum', 'sanos'], ['UnHealthyHostCount', 'Maximum', 'no sanos']], { w: 12 }),
  cw('ALB: conexiones activas', 'AWS/ApplicationELB', [['ActiveConnectionCount', 'Sum']], { w: 12 }),
  row('API Gateway (HTTP API)'),
  cw('API Gateway: peticiones', 'AWS/ApiGateway', [['Count', 'Sum']], { w: 8 }),
  cw('API Gateway: errores 4xx/5xx', 'AWS/ApiGateway', [['4xx', 'Sum', '4xx'], ['5xx', 'Sum', '5xx']], { w: 8, description: 'Los 401/403 del JWT authorizer de Entra ID aparecen como 4xx.' }),
  cw('API Gateway: latencia', 'AWS/ApiGateway', [['Latency', 'Average', 'total'], ['IntegrationLatency', 'Average', 'integración']], { unit: 'ms', w: 8 }),
  row('Red y frontend'),
  cw('NAT Gateway: bytes salientes', 'AWS/NATGateway', [['BytesOutToDestination', 'Sum']], { unit: 'bytes', w: 8 }),
  cw('NAT Gateway: errores de asignación de puertos', 'AWS/NATGateway', [['ErrorPortAllocation', 'Sum']], { w: 8 }),
  cw('CloudFront: peticiones y tasa de error', 'AWS/CloudFront', [['Requests', 'Sum', 'peticiones'], ['TotalErrorRate', 'Average', '% error']], { w: 8, dimensions: { Region: 'Global' } }),
  row('EC2 y nodos EKS'),
  cw('EC2: CPU % por instancia', 'AWS/EC2', [['CPUUtilization']], { unit: 'percent', w: 12, dimensions: { InstanceId: '*' } }),
  cw('EC2: fallos de status check', 'AWS/EC2', [['StatusCheckFailed', 'Maximum']], { w: 12, dimensions: { InstanceId: '*' } }),
], [], { refresh: '5m', from: 'now-6h' });

// ---------------------------------------------------------------------------
// 7. Logs explorer
// ---------------------------------------------------------------------------
reset();
dashboards['logs.json'] = dashboard('et-logs', 'ET Sales · Logs', 'Búsqueda de logs en Loki: pods de EKS y contenedores Docker de las EC2.', ['et-sales', 'logs'], [
  lokiTs('Volumen de logs por origen', [['sum by (source, node) (count_over_time({source=~"$source"}[1m]))', '{{source}} {{node}}']], { w: 24 }),
  logs('Logs', '{source=~"$source", node=~"$node"} |~ "$search"', { h: 20 }),
], [
  { name: 'source', label: 'Origen', type: 'custom', query: 'eks,ec2', multi: true, includeAll: true, allValue: '.+', current: { selected: true, text: ['All'], value: ['$__all'] }, options: [] },
  queryVar('node', 'Nodo', 'label_values(up{job=~"node-exporter|kubernetes-pods"}, node)', { ds: PROM }),
  { name: 'search', label: 'Buscar', type: 'textbox', query: '', current: { text: '', value: '' } },
], { refresh: '30s', from: 'now-1h' });

fs.mkdirSync(out, { recursive: true });
for (const [file, json] of Object.entries(dashboards)) {
  fs.writeFileSync(path.join(out, file), JSON.stringify(json, null, 2) + '\n');
  console.log('wrote', file, json.panels.length, 'panels');
}
