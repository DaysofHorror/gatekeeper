<?php
// Quick health check: visit https://bedroomcodestudios.co.uk/gatekeeper/api/ in a browser.
require __DIR__ . '/store.php';
$db = gk_read(GK_REPORTS);
$n = 0; $d = 0;
foreach ($db as $e) { if (($e['type'] ?? '') === 'number') { $n++; } else { $d++; } }
$writable = is_dir(GK_DATA_DIR) ? is_writable(GK_DATA_DIR) : is_writable(dirname(GK_DATA_DIR));
gk_json([
    'service' => 'Gatekeeper shared scam reports',
    'status' => $writable ? 'ok' : 'data folder not writable',
    'numbers_reported' => $n,
    'websites_reported' => $d,
]);
