package com.jobradar.application.api;

import java.net.URI;

/** Where the web app sends the browser to grant {@code gmail.send}. */
record ConsentUrlResponse(URI url) {}
