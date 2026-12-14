<?php
// POST {"type":"number"|"link","value":"...","reason":"...","reporter":"<install id>"}
require __DIR__ . '/store.php';

if ($_SERVER['REQUEST_METHOD'] !== 'POST') {
    gk_json(['ok' => false, 'error' => 'POST only'], 405);
}

$in = json_decode(file_get_contents('php://input'), true);
if (!is_array($in)) { gk_json(['ok' => false, 'error' => 'bad json'], 400); }

$type = $in['type'] ?? '';
$value = strtolower(trim((string)($in['value'] ?? '')));
$reason = substr(strip_tags((string)($in['reason'] ?? '')), 0, 120);
$reporter = substr(preg_replace('/[^a-f0-9-]/i', '', (string)($in['reporter'] ?? '')), 0, 40);

if ($type === 'number') {
    $value = preg_replace('/[^0-9+]/', '', $value);
    if (!preg_match('/^\+?[0-9]{6,15}$/', $value)) { gk_json(['ok' => false, 'error' => 'bad number'], 400); }
} elseif ($type === 'link') {
    $value = preg_replace('/^www\./', '', rtrim($value, '.'));
    if (!preg_match('/^[a-z0-9-]+(\.[a-z0-9-]+)+$/', $value) || strlen($value) > 253) {
        gk_json(['ok' => false, 'error' => 'bad domain'], 400);
    }
} else {
    gk_json(['ok' => false, 'error' => 'bad type'], 400);
}
if ($reporter === '') { gk_json(['ok' => false, 'error' => 'no reporter'], 400); }

// Simple rate limit per internet address (stored as a hash, not the address itself).
$ipKey = hash('sha256', ($_SERVER['REMOTE_ADDR'] ?? '') . 'gatekeeper');
$hour = gmdate('YmdH');
$allowed = gk_update(GK_RATE, function (&$rate) use ($ipKey, $hour) {
    foreach ($rate as $k => $v) { if (($v['h'] ?? '') !== $hour) { unset($rate[$k]); } }
    $count = ($rate[$ipKey]['c'] ?? 0) + 1;
    $rate[$ipKey] = ['h' => $hour, 'c' => $count];
    return $count <= GK_MAX_PER_HOUR;
});
if (!$allowed) { gk_json(['ok' => false, 'error' => 'slow down'], 429); }

$key = $type . ':' . $value;
$now = time();
gk_update(GK_REPORTS, function (&$db) use ($key, $type, $value, $reason, $reporter, $now) {
    if (!isset($db[$key])) {
        $db[$key] = ['type' => $type, 'value' => $value, 'reporters' => [], 'reasons' => [], 'first' => $now, 'last' => $now];
    }
    if (!in_array($reporter, $db[$key]['reporters'], true) && count($db[$key]['reporters']) < 100) {
        $db[$key]['reporters'][] = $reporter;
    }
    if ($reason !== '' && count($db[$key]['reasons']) < 5 && !in_array($reason, $db[$key]['reasons'], true)) {
        $db[$key]['reasons'][] = $reason;
    }
    $db[$key]['last'] = $now;
});

gk_json(['ok' => true]);
