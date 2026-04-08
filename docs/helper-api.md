# Helper API Prototype

Control API base URL: `http://127.0.0.1:17879`

HTTP proxy listener: `0.0.0.0:17878`

## Endpoints

### `GET /traffic`

Returns the recent traffic list.

### `GET /mocks`

Returns the current mock rule list.

### `POST /mocks`

Creates or replaces a rule keyed by `method + path`.

Request body:

```json
{
  "method": "GET",
  "hostPattern": null,
  "path": "/v1/profile",
  "statusCode": 200,
  "body": "{\"name\":\"Taylor\"}",
  "enabled": true
}
```

### `DELETE /mocks/{method}/{path}`

Deletes the current rule for the given `method + path`.

Example:

```text
DELETE /mocks/GET/v1%2Fprofile
```

### `POST /attach`

Binds the helper to the currently selected emulator and app package.

Request body:

```json
{
  "emulatorId": "emulator-5554",
  "appPackage": "com.example.debug"
}
```

### `GET /attach`

Returns the current attach state.

## Notes

- The current implementation stores state in memory only.
- Emulator proxy should point to `10.0.2.2:17878`.
- HTTPS MITM is intentionally out of scope for this prototype.
- The plugin already uses this HTTP boundary, so the helper can be moved into an external process without redesigning the UI layer.
