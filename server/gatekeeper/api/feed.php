<?php
// GET -> {"updated":..., "numbers":[...], "domains":[...]}
require __DIR__ . '/store.php';

$db = gk_read(GK_REPORTS);
$numbers = [];
$domains = [];
foreach ($db as $entry) {
    if (count($entry['reporters'] ?? []) < GK_MIN_REPORTERS) { continue; }
    if (($entry['type'] ?? '') === 'number') { $numbers[] = $entry['value']; }
    if (($entry['type'] ?? '') === 'link') { $domains[] = $entry['value']; }
}
header('Cache-Control: public, max-age=300');
gk_json(['updated' => time(), 'numbers' => array_values($numbers), 'domains' => array_values($domains)]);
