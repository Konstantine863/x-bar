package com.xrayclient.app.awg;

interface IAwgPing {
    long probe(String config, String url, String method, int timeoutMs, String mode);
}
