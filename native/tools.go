//go:build tools

// Package tools pins the age CLI binaries bundled into the app.
package tools

import (
	_ "filippo.io/age/cmd/age"
	_ "filippo.io/age/cmd/age-keygen"
)
