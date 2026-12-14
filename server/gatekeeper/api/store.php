<?php
// Gatekeeper shared scam reports: storage helpers.
// Reports live in ../data/reports.json (blocked from the web by data/.htaccess).

const GK_DATA_DIR = __DIR__ . '/../data';
const GK_REPORTS = GK_DATA_DIR . '/reports.json';
const GK_RATE = GK_DATA_DIR . '/rate.json';

// How many different people must report something before it goes into everyone's feed.
// 1 while you're testing; raise to 2 or 3 once other people use the app.
const GK_MIN_REPORTERS = 1;

// Max reports from one internet address per hour (stops spam).
const GK_MAX_PER_HOUR = 40;

function gk_json($data, $code = 200) {
    http_response_code($code);
    header('Content-Type: application/json; charset=utf-8');
    header('Cache-Control: no-store');
    echo json_encode($data);
    exit;
}

/** Opens a JSON file, lets $change edit the array, saves it. Locked so two reports can't clash. */
function gk_update($file, callable $change) {
    if (!is_dir(GK_DATA_DIR)) { @mkdir(GK_DATA_DIR, 0755, true); }
    $fp = fopen($file, 'c+');
    if (!$fp) { gk_json(['ok' => false, 'error' => 'storage'], 500); }
    flock($fp, LOCK_EX);
    $raw = stream_get_contents($fp);
    $data = $raw ? json_decode($raw, true) : [];
    if (!is_array($data)) { $data = []; }
    $result = $change($data);
    ftruncate($fp, 0);
    rewind($fp);
    fwrite($fp, json_encode($data));
    fflush($fp);
    flock($fp, LOCK_UN);
    fclose($fp);
    return $result;
}

function gk_read($file) {
    if (!file_exists($file)) { return []; }
    $fp = fopen($file, 'r');
    if (!$fp) { return []; }
    flock($fp, LOCK_SH);
    $raw = stream_get_contents($fp);
    flock($fp, LOCK_UN);
    fclose($fp);
    $data = json_decode($raw, true);
    return is_array($data) ? $data : [];
}
