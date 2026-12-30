#!/usr/bin/env node
/**
 * Kiểm tra key i18n: quét `t('a.b')` (key tĩnh) trong src/ và đối chiếu với src/locales/{vi,en,lo}.json.
 * Key động (t(`status.${x}`)) được khai báo trong DYNAMIC bên dưới — thêm vào đây khi thêm enum mới.
 *   node scripts/check-i18n.mjs          → báo key thiếu / thừa, exit 1 nếu thiếu
 *   node scripts/check-i18n.mjs --keys   → in toàn bộ key đang dùng
 */
import fs from 'node:fs'
import path from 'node:path'
import { fileURLToPath } from 'node:url'

const root = path.resolve(path.dirname(fileURLToPath(import.meta.url)), '..')
const SRC = path.join(root, 'src')

const DYNAMIC = {
  campaignStatus: ['DRAFT', 'PENDING_APPROVAL', 'SCHEDULED', 'RUNNING', 'PAUSED', 'COMPLETED', 'REJECTED', 'CANCELLED'],
  segmentStatus: ['BUILDING', 'READY', 'FAILED', 'ARCHIVED'],
  segmentType: ['FILE', 'QUERY', 'SUBTRACT', 'AUDIENCE', 'EVENT', 'CAMPAIGN_OUTCOME'],
  priceStatus: ['DRAFT', 'LOCKED', 'ENDED'],
  activeStatus: ['ACTIVE', 'LOCKED', 'REVOKED'],
  role: ['SUPER_ADMIN', 'USER', 'OWNER', 'ADMIN', 'MEMBER'],
  channel: ['SMS', 'WHATSAPP', 'USSD'],
  // bảng Hiệu quả theo hành động (tab Thông tin chiến dịch): tiêu đề cột và chú thích ⓘ
  'campaign.actionStats.col': ['action', 'sendRate', 'sent', 'failed', 'openRate', 'opens', 'clickRate', 'clicks', 'conversionRate', 'conversions', 'uplift'],
  'campaign.actionStats.hint': ['sendRate', 'sent', 'failed', 'openRate', 'opens', 'clickRate', 'clicks', 'conversionRate', 'conversions', 'uplift'],
  actionType: ['TOP_UP', 'ADD_MONEY', 'ADD_PROMOTION', 'ADD_DATA', 'ADD_SMS', 'ADD_CALL_MINUTES', 'NOTIFICATION_SMS', 'NOTIFICATION_WHATSAPP', 'NOTIFICATION_USSD'],
  perm: ['WORKSPACE_VIEW', 'WORKSPACE_UPDATE', 'MEMBER_ADD', 'MEMBER_MANAGE', 'CAMPAIGN_VIEW', 'CAMPAIGN_CREATE', 'CAMPAIGN_UPDATE', 'CAMPAIGN_SUBMIT', 'CAMPAIGN_APPROVE', 'CAMPAIGN_DELETE', 'SEGMENT_MANAGE', 'SECRET_KEY_MANAGE', 'REPORT_VIEW', 'CAMPAIGN_CANCEL', 'SEGMENT_VIEW', 'AUDIT_VIEW'],
  permGroup: ['WORKSPACE', 'MEMBER', 'CAMPAIGN', 'SEGMENT', 'SECRET_KEY', 'REPORT'],
  'nav.group': ['operate', 'workspace', 'system'],
  nav: ['dashboard', 'campaigns', 'approvals', 'segments', 'workspaceInfo', 'members', 'priceQuotes', 'auditLogs', 'systemDashboard', 'adminWorkspaces', 'adminUsers', 'adminRoles', 'adminSending', 'adminUssdScripts', 'adminUssdWebservices', 'sync', 'subscriberData'],
  'layout.themes': ['light', 'dark', 'system'],
  metric: ['sent', 'opens', 'clicks', 'conversions'],
  'campaign.mode': ['OFFICIAL', 'TEST', 'OFFICIAL_desc', 'TEST_desc'],
  'campaign.type': ['STATIC', 'EVENT', 'STATIC_desc', 'EVENT_desc'],
  'campaign.notConverted.reason': ['GOAL_NOT_AUTO', 'GOAL_NO_CONDITIONS'],
  'umoney.credit.status': ['SUCCESS', 'FAILED', 'UNKNOWN'],
  'ussd.perm': ['SCRIPT_VIEW', 'WEBSERVICE_VIEW'],
  'ussd.pushType': ['1', '2'],
  'ussd.stateType': ['0', '1', '2', '3'],
  'ussd.status': ['0', '1'],
  'ussd.test.result': ['INSERTED', 'DUPLICATE'],
  'ussd.editor.pushTypeHint': ['1', '2'],
  'ussd.editor.charSetN': ['1', '2'],
  'ussd.ws.wsType': ['1', '2'],
  'ussd.ws.wsTypeDesc': ['1', '2'],
  'ussd.ws.responseType': ['1', '2'],
  'ussd.ws.cred': ['NONE', 'KEEP', 'SET', 'CLEAR'],
  'ussd.ws.var': ['msisdn', 'isdn', 'input', 'request_id', 'transaction_id', 'campaign_id', 'username', 'password'],
  'dashboard.effect.biz': ['revenue', 'reactivated', 'upgraded', 'appUsers'],
  'dashboard.effect.bizWhy': ['revenue', 'reactivated', 'upgraded', 'appUsers'],
  'contact.type': ['BLACKLIST', 'VIP', 'INTERNAL', 'ENTERPRISE', 'OPT_OUT'],
  'campaign.history': ['CREATE', 'SUBMIT', 'APPROVE', 'REJECT', 'PAUSE', 'RESUME', 'CANCEL', 'START', 'COMPLETE', 'AUTO_STOP', 'RERUN'],
  'campaign.event': ['SIM_ACTIVATION_D0', 'TOPUP_FIRST_TIME', 'PACKAGE_EXPIRING_D3', 'BIRTHDAY'],
  'campaign.wizard.steps': ['basics', 'audience', 'actions', 'schedule', 'goal', 'review'],
  'campaign.wizard.stepDesc': ['basics', 'audience', 'actions', 'schedule', 'goal', 'review'],
  'campaign.wizard.mode': ['SEQUENTIAL', 'PARALLEL'],
  'campaign.wizard.schedule': ['NOW', 'ONCE', 'RECURRING', 'NOW_desc', 'ONCE_desc', 'RECURRING_desc', 'AFTER_INTERVAL', 'FIXED_DAY_IN_PERIOD', 'AFTER_INTERVAL_desc', 'FIXED_DAY_IN_PERIOD_desc'],
  'campaign.wizard.unit': ['DAY', 'WEEK', 'MONTH'],
  'campaign.wizard.unitTitle': ['DAY', 'WEEK', 'MONTH'],
  'campaign.wizard.everyOne': ['DAY', 'WEEK', 'MONTH'],
  'campaign.wizard.ordinal': ['1', '2', '3', '4', '-1'],
  'campaign.wizard.goal': ['AUTO_OCS', 'MANUAL_FILE', 'NONE', 'AUTO_OCS_desc', 'MANUAL_FILE_desc', 'NONE_desc'],
  'campaign.wizard.err': ['name', 'segment', 'allocation', 'noAction', 'content', 'smsLong', 'unknownParam', 'trackingLink', 'amount', 'giftAmount', 'start', 'endBeforeStart', 'budget', 'testLimit', 'eventTemplate', 'sender', 'senderUnavailable', 'validityDays', 'condition', 'goalCondition', 'end', 'frames', 'frameTime', 'frameEvery', 'frameWeekdays', 'frameMaxRuns', 'chainSource', 'inheritType', 'relativeOffset', 'relativeTime', 'relativeDay', 'relativeInvalid', 'brand', 'waTemplate', 'waHeader', 'waHeaderUrl', 'waParams', 'ussdScript'],
  'notif.type': ['CAMPAIGN_PENDING_APPROVAL', 'CAMPAIGN_APPROVED', 'CAMPAIGN_REJECTED', 'CAMPAIGN_STARTED', 'CAMPAIGN_COMPLETED', 'CAMPAIGN_AUTO_STOPPED'],
  'notif.body': ['CAMPAIGN_PENDING_APPROVAL', 'CAMPAIGN_APPROVED', 'CAMPAIGN_REJECTED', 'CAMPAIGN_STARTED', 'CAMPAIGN_COMPLETED', 'CAMPAIGN_AUTO_STOPPED'],
  'notif.filter': ['ALL', 'UNREAD', 'READ'],
  'notif.emptyFilter': ['UNREAD', 'READ'],
  weekday: ['0', '1', '2', '3', '4', '5', '6'],
  weekdayLong: ['0', '1', '2', '3', '4', '5', '6'],
  langName: ['LO', 'EN', 'VI'],
  op: ['EQ', 'NEQ', 'GT', 'GTE', 'LT', 'LTE', 'BETWEEN', 'IN', 'IS_NULL'],
  opEvent: ['EQ', 'NEQ', 'IN'],
  attr: ['isdn', 'gender', 'customer_age', 'tenure', 'act_status', 'sub_type', 'cust_type_id', 'type_of_sim', 'active_datetime', 'is_register', 'province_code_active', 'district_code_active', 'area_type_active', 'province_code_home', 'province_code_reg', 'bts_code_active', 'product_code', 'data_package', 'real_package_data', 'num_register_day', 'g_register_times', 'g_register_charge', 'num_usage_day', 'num_usage_day_4g', 'num_usage_day_5g', 'g_volume', 't_tot_charge', 't_org_charge', 'v_tot_charge', 'v_duration', 'v_times', 's_tot_charge', 's_times', 'vas_org_charge', 'is_15c3d', 'calling_flag', 're_amount', 're_times', 'digital_topup', 'balance_basic', 'balance_promotion', 'type_of_device', 'brand', 'infras_data_4g', 'infras_data_5g', 'volte', 'active_umoney', 'login_superapp', 'laostv_total_volume', 'status', 't_prom_charge', 'g_org_charge', 'g_tot_charge', 'bal_8', 'bal_10', 'bal_11', 'bal_12', 'bal_13', 'bal_14', 'bal_15', 'bal_17', 'bal_19', 'bal_24', 'bal_28', 'model', 'laostv_volumeup', 'laostv_volumedown', 'device_type', 'is_smartphone', 'province', 'package', 'g_volume_gb', 'vas_registered'],
  // nhóm thuộc tính lọc (SegmentEnums.AttributeGroup)
  attrGroup: ['PROFILE', 'LOCATION', 'PACKAGE', 'USAGE', 'RECHARGE', 'BALANCE', 'DEVICE', 'SERVICE', 'EVENT'],
  // = mã BE thực ghi (QA DEV-009, CT §8) — giữ khớp ACTIONS / ENTITIES của AuditLogPage
  auditAction: ['LOGIN', 'CREATE', 'UPDATE', 'DELETE', 'SUBMIT', 'APPROVE', 'REJECT', 'PAUSE', 'RESUME', 'CANCEL', 'LOCK', 'UNLOCK', 'CHANGE_ROLE', 'CHANGE_PASSWORD', 'RESET_PASSWORD', 'IMPORT', 'EXPORT', 'TEST', 'TEST_SEND', 'TEST_CHARGE', 'ARCHIVE', 'UNARCHIVE', 'RUN', 'SUBMIT_CHAIN', 'APPROVE_CHAIN', 'REJECT_CHAIN', 'PAUSE_CHAIN', 'RESUME_CHAIN', 'STOP_CHAIN', 'CLONE_CHAIN', 'ADD_TO_GROUP', 'REMOVE_FROM_GROUP', 'RERUN'],
  auditEntity: ['USER', 'WORKSPACE', 'MEMBER', 'ROLE_PERMISSION', 'PRICE_QUOTE', 'CAMPAIGN', 'CAMPAIGN_GROUP', 'SEGMENT', 'SENDER_NUMBER', 'NOTIFICATION_SETTING', 'MAIL_SETTING', 'CHARGING_GATEWAY', 'UMONEY_GATEWAY', 'BCCS3_SOURCE', 'AUDIT_LOG', 'DASHBOARD', 'DB_CONNECTION', 'SYNC_PROCESS', 'SYNC_DEPENDENCY', 'SYNC_TARGET_TABLE', 'SYNC_RUN', 'SUBSCRIBER_SNAPSHOT'],
  auditStatus: ['SUCCESS', 'FAILED'],
  extSystem: ['SMS_SOAP', 'SMPP', 'SMS_HTTP', 'CGGW', 'UMONEY', 'ADA_WHATSAPP', 'USSD_PUSH', 'BCCS3', 'SMTP', 'VSA'],
  extSource: ['USER', 'ENGINE', 'INBOUND'],
  // template WhatsApp của ADA (V31)
  'whatsapp.header': ['IMAGE', 'VIDEO', 'DOCUMENT', 'TEXT'],
  'whatsapp.category': ['MARKETING', 'UTILITY', 'AUTHENTICATION'],
  'whatsapp.status': ['APPROVED', 'PENDING', 'REJECTED'],
  'auditMode.hint': ['PROD', 'DEV'],
  // Nhóm chiến dịch & chuỗi kế thừa (V23, contract §25)
  'chain.role': ['ROOT', 'INHERITED', 'INDEPENDENT'],
  'chain.inherit': ['NOT_CONVERTED', 'CONVERTED', 'FAILED_DELIVERY'],
  'chain.inheritDesc': ['NOT_CONVERTED', 'CONVERTED', 'FAILED_DELIVERY'],
  'chain.reason': ['SOURCE_NO_WHATSAPP', 'SCHEDULE_TOO_EARLY', 'SCHEDULE_AFTER_NEXT_ROOT', 'SCHEDULE_AFTER_ROOT_END', 'SCHEDULE_KIND_MISMATCH', 'SCHEDULE_NO_DAY'],
  'chain.runError': ['INCOMPLETE', 'KIND_MISMATCH', 'NO_DAY', 'TOO_EARLY', 'AFTER_NEXT_ROOT', 'AFTER_ROOT_END', 'SOURCE_SKIPPED'],
  'group.inheritBlocked': ['EMPTY', 'NO_SOURCE'],
  'chain.p01': ['title', 'desc', 'confirm'],
  'chain.p02': ['title', 'desc', 'confirm'],
  'chain.p03': ['title', 'desc', 'confirm'],
  'chain.p04': ['title', 'desc', 'confirm'],
  'chain.p05': ['title', 'desc', 'confirm'],
  'chain.p08': ['title', 'desc', 'confirm'],
  'sending.kind': ['SHORTCODE', 'BRANDNAME'],
  'sending.status': ['enabled', 'disabled'],
  'sending.sheet.tab': ['info', 'connection', 'scope', 'policy'],
  'sending.protocol': ['NONE', 'SMPP', 'HTTP', 'SOAP', 'NONE_desc', 'SMPP_desc', 'HTTP_desc', 'SOAP_desc'],
  'sending.test': ['OK', 'TIMEOUT', 'REFUSED', 'UNKNOWN_HOST', 'AUTH_FAILED', 'REJECTED', 'PROTOCOL_ERROR', 'ERROR'],
  'sending.pol.silentMode': ['INHERIT', 'CUSTOM', 'OFF'],
  chart: ['chart', 'table'],
  'sync.runStatus': ['RUNNING', 'SUCCESS', 'FAILED', 'BLOCKED'],
  'sync.runBy': ['SCHEDULER', 'MANUAL'],
  'sync.sourceType': ['ORACLE', 'HIVE', 'POSTGRES', 'MYSQL', 'MARIADB'],
  'sync.strategy': ['TRUNCATE_LOAD', 'APPEND_SNAPSHOT', 'APPEND_ALL', 'DAY_PARTITION', 'TRUNCATE_LOAD_desc', 'APPEND_SNAPSHOT_desc', 'APPEND_ALL_desc', 'DAY_PARTITION_desc'],
  'sync.tabs': ['processes', 'databases', 'history'],
  'subscriberData.source': ['SYNC', 'UPLOAD'],
  'sync.cron.mode': ['MANUAL', 'DAILY', 'WEEKLY', 'MONTHLY', 'HOURS', 'MINUTES', 'CUSTOM'],
  'sync.cron.dow': ['1', '2', '3', '4', '5', '6', '7'],
  'sync.run.title': ['run', 'force', 'retry'],
  'sync.run.confirm': ['run', 'force', 'retry'],
  'sync.run.effect': ['TRUNCATE_LOAD', 'APPEND_SNAPSHOT', 'APPEND_ALL', 'DAY_PARTITION'],
  // key nằm trong biểu thức điều kiện, regex không bắt được
  dashboard: ['morning', 'afternoon', 'evening'],
  'campaign.wizard': ['noBrand', 'noSender', 'brandDefault', 'senderNone'],
  adminWs: ['lockDesc', 'unlockDesc'],
  sync: ['on', 'off'],
  'charging.balType': ['1', '8', '10', '11', '12', '13', '14', '15', '17', '19', '20', '24', '28'],
  // pages/admin/cggwErrors.ts
  'charging.err': ['201',  '202',  '203',  '204',  '205',  '401',  '402',  '403',  '404',  '405',  '409',  '440',  '600',  '601',  '700',  '701',  '702',  '703',  '800',  '801',  '803',  '804',  '900'],
  'charging.errHint': ['201', '203', '204', '401', '404', '405'],
  'charging.errGroup': ['6', '7', '8', '9', 'unknown'],
  'sync.db': ['testOk', 'testFailed', 'testOkShort', 'testFailedShort'],
  'mail.kind': ['CAMPAIGN_SEND_FAILED', 'CAMPAIGN_COMPLETED'],
  'mail.status': ['PENDING', 'SENT', 'FAILED', 'SKIPPED'],
  'mail.securityOpt': ['STARTTLS', 'SSL', 'NONE'],
  'campaign.nextSend.state': ['SENT_ALL', 'EVENT_UNSUPPORTED', 'NO_SEGMENT', 'NO_SMS', 'DISPATCH_OFF'],
  'campaign.nextSend': ['planned', 'estimate', 'sourcePlanned', 'sourceEstimate'],
  'segment.sourceDesc': ['QUERY', 'FILE', 'SUBTRACT', 'AUDIENCE'],
  // tệp AUDIENCE — nguồn BCCS3 Audience API
  audienceOp: ['IS', 'NOT', 'LIKE', 'NOT_LIKE', 'GREATER_THAN', 'GREATER_EQUAL_THAN', 'LESS_THAN', 'LESS_EQUAL_THAN'],
  'segment.aud.err': ['table', 'phone', 'column', 'operator', 'value'],
  'campaign.wizard.delayUnit': ['DAY', 'HOUR', 'MINUTE'],
}

function walk(dir) {
  return fs.readdirSync(dir, { withFileTypes: true }).flatMap((d) => {
    const p = path.join(dir, d.name)
    if (d.isDirectory()) return d.name === 'locales' ? [] : walk(p)
    return /\.(tsx?|jsx?)$/.test(d.name) ? [p] : []
  })
}

const used = new Set()
const re = /\bt\(\s*['"]([a-zA-Z0-9_.]+)['"]/g
for (const f of walk(SRC)) {
  const src = fs.readFileSync(f, 'utf8')
  for (const m of src.matchAll(re)) used.add(m[1])
}
for (const [prefix, vals] of Object.entries(DYNAMIC)) for (const v of vals) used.add(`${prefix}.${v}`)

if (process.argv.includes('--keys')) {
  console.log([...used].sort().join('\n'))
  process.exit(0)
}

const flat = (o, p = '') => Object.entries(o).flatMap(([k, v]) => (v && typeof v === 'object' ? flat(v, `${p}${k}.`) : [`${p}${k}`]))
let missingAny = false
for (const lang of ['vi', 'en', 'lo']) {
  const file = path.join(SRC, 'locales', `${lang}.json`)
  const have = new Set(flat(JSON.parse(fs.readFileSync(file, 'utf8'))))
  // key i18next plural: a_one / a_other
  const has = (k) => have.has(k) || have.has(`${k}_one`) || have.has(`${k}_other`)
  const missing = [...used].filter((k) => !has(k)).sort()
  const unused = [...have].filter((k) => !used.has(k) && !used.has(k.replace(/_(one|other)$/, ''))).sort()
  if (missing.length) missingAny = true
  console.log(`[${lang}] dùng ${used.size} key · thiếu ${missing.length} · không dùng ${unused.length}`)
  if (missing.length) console.log('  thiếu: ' + missing.join(', '))
  if (unused.length && process.argv.includes('--unused')) console.log('  không dùng: ' + unused.join(', '))
}
process.exit(missingAny ? 1 : 0)
