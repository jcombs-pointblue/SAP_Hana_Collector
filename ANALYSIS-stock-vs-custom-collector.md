# Stock SAP UM Collector vs Custom RFC Collector — Field Name Analysis

## Overview

The stock Micro Focus `daas-sapum-native-4.1.9.0000` collector and our custom `RfcCollectionService` both use SAP JCo/RFC to collect accounts and permissions. This document details the differences in JSON output field names between the two implementations.

The stock collector dynamically builds JSON keys from the template's `read-attrs` / `app-name` values, using `BapiData` to process the BAPI_USER_GET_DETAIL response. Our collector hardcodes field extraction and uses simpler key names.

---

## Account Collection

### How the Stock Collector Works

1. The template's `schema-map-filter.generic-map` entries define `app-name` values (e.g., `USERNAME:BAPIBNAME`, `ADDRESS:FULLNAME`)
2. IG sends these as `read-attrs` in the collection request
3. `UserGetDetail.setReplyData()` iterates `read-attrs` and for each one:
   - If it contains `:` (e.g., `ADDRESS:FULLNAME`), splits into structure name + field name, reads from that JCo structure
   - Special case: `USERNAME` → stored as `USERNAME:BAPIBNAME`
   - Special case: `LOCKUSER` → skipped (handled by BapiData)
4. `BapiData.processStringAttrs()` does additional transformations:
   - `LOGONDATA:USTYP` → outputs **`privileged`** ("true"/"false") AND **`description`** (user type label like "Dialog User")
   - `ISLOCKED` → outputs **`ISLOCKED`** with value "true"/"false" (lowercase)
   - `DEFAULTS:LANGU` → converts SAP lang code to ISO code
   - All other attrs → output key = the read-attr name itself

### Field Name Comparison

| IG view-name | Stock app-name | Stock JSON Key | Stock Value | Our JSON Key | Our Value | Match? |
|---|---|---|---|---|---|---|
| `accountId` | `USERNAME:BAPIBNAME` | `USERNAME:BAPIBNAME` | SAP username | `USERNAME` | SAP username | **No** — different key |
| `name` | `ADDRESS:FULLNAME` | `ADDRESS:FULLNAME` | Full name | `FULLNAME` | Full name | **No** — different key |
| `description` | `description` | `description` | User type label (e.g., "Dialog User") | `FUNCTION` | Job function from ADDRESS | **No** — different key AND different data |
| `disabled` | `ISLOCKED` | `ISLOCKED` | `"true"` / `"false"` (lowercase) | `LOCKED` | `"TRUE"` / `"FALSE"` (uppercase) | **No** — different key and case |
| `privileged` | `privileged` | `privileged` | `"true"` / `"false"` | `privileged` | `"true"` / `"false"` | **Yes** |
| `aliases` | `USERNAME:BAPIBNAME` | `USERNAME:BAPIBNAME` | SAP username | `USERNAME` | SAP username | **No** — different key |
| `connAcctId` | `USERNAME:BAPIBNAME` | `USERNAME:BAPIBNAME` | SAP username | `USERNAME` | SAP username | **No** — different key |
| `type` | *(not in stock)* | — | — | `userTypeName` | "Dialog User", etc. | N/A — not in stock |

### Additional Fields in Our Collector (not in stock template)

| Our JSON Key | Source | Description |
|---|---|---|
| `FIRSTNAME` | ADDRESS.FIRSTNAME | First name |
| `LASTNAME` | ADDRESS.LASTNAME | Last name |
| `E_MAIL` | ADDRESS.E_MAIL | Email address |
| `DEPARTMENT` | ADDRESS.DEPARTMENT | Department |
| `GLTGV` | LOGONDATA.GLTGV | Valid from date |
| `GLTGB` | LOGONDATA.GLTGB | Valid to date |
| `USTYP` | LOGONDATA.USTYP | User type code (A/B/C/L/S) |
| `userTypeName` | Derived from USTYP | User type label |
| `LANGU` | DEFAULTS.LANGU | Language code |
| `MODDATE` | LASTMODIFIED.MODDATE | Last modified date |
| `MODTIME` | LASTMODIFIED.MODTIME | Last modified time |

### Impact

Our account template's `app-name` values are paired with our JSON keys, so collection works correctly with our template. However, our collector **cannot be used with the stock SAP UM account template** because the `app-name` values don't match our JSON keys.

To make them interchangeable, our code would need to output:
- `USERNAME:BAPIBNAME` instead of `USERNAME`
- `ADDRESS:FULLNAME` instead of `FULLNAME`
- `ISLOCKED` instead of `LOCKED` (with lowercase "true"/"false")
- `description` derived from USTYP (not FUNCTION)

---

## Permission Collection (Activity Groups / Roles)

### Field Name Comparison

| IG view-name | Stock JSON Key | Our JSON Key | Match? |
|---|---|---|---|
| `permissionId` | `ROLE:Z_ROLENAME` | `ROLE:Z_ROLENAME` | **Yes** |
| `name` | `name` (AGR_NAME value) | `name` (AGR_NAME value) | **Yes** |
| `description` | `description` (from AGR_TEXTS) | `description` (from AGR_TEXTS) | **Yes** |
| `provAttribute` | `ACTIVITYGROUPS:AGR_NAME` | `ACTIVITYGROUPS:AGR_NAME` | **Yes** |
| `assignable` | `true` (boolean) | `true` (boolean) | **Yes** |
| `type` | `"Composite Role"` / `"Single Role"` | `"Composite Role"` / `"Single Role"` | **Yes** |

### Permission ID Prefixes

| Permission Type | Stock Prefix | Our Prefix | Match? |
|---|---|---|---|
| Activity Groups (Roles) | `ROLE:` | `ROLE:` | **Yes** |
| Profiles | *(no prefix)* | *(no prefix)* | **Yes** |
| Transaction Codes | `TCODE:` | `TCODE:` | **Yes** |
| User Groups | `GROUP:` | `GROUP:` | **Yes** |

---

## Permission Assignments (Holder-to-Permission Mapping)

### Field Name Comparison

| IG view-name | Stock JSON Key | Our JSON Key | Match? |
|---|---|---|---|
| `permissionId` | `ROLE:Z_ROLENAME` | `ROLE:Z_ROLENAME` | **Yes** |
| `holderLink` | `holderLink` (UNAME) | `holderLink` (UNAME) | **Yes** |
| `revocable` | boolean (from COL_FLAG) | boolean (from COL_FLAG) | **Yes** |
| `startTime` | milliseconds since epoch | milliseconds since epoch | **Yes** |
| `endTime` | milliseconds since epoch | milliseconds since epoch | **Yes** |

---

## Permission Hierarchy

### Activity Group Hierarchy (Role-to-Role)

| IG view-name | Stock JSON Key | Our JSON Key | Match? |
|---|---|---|---|
| `parentPermissionId` | `ROLE:PARENT_ROLE` | `ROLE:PARENT_ROLE` | **Yes** |
| `childPermissionId` | `ROLE:CHILD_ROLE` | `ROLE:CHILD_ROLE` | **Yes** |

### TCode Hierarchy (Role-to-TCode)

| IG view-name | Stock JSON Key | Our JSON Key | Match? |
|---|---|---|---|
| `parentPermissionId` | `ROLE:Z_ROLENAME` | `ROLE:Z_ROLENAME` | **Yes** |
| `childPermissionId` | `TCODE:SU01` | `TCODE:SU01` | **Yes** |

### Profile Hierarchy (Composite-to-Sub)

| IG view-name | Stock JSON Key | Our JSON Key | Match? |
|---|---|---|---|
| `parentPermissionId` | profile name | profile name | **Yes** |
| `childPermissionId` | sub-profile name | sub-profile name | **Yes** |

---

## User Groups

### Group Definition

| IG view-name | Stock JSON Key | Our JSON Key | Match? |
|---|---|---|---|
| `permissionId` | `GROUP:GROUPNAME` | `GROUP:GROUPNAME` | **Yes** |
| `name` | group name | group name | **Yes** |
| `description` | from USGRPT | from USGRPT | **Yes** |
| `provAttribute` | `GROUPS:USERGROUP` | `GROUPS:USERGROUP` | **Yes** |
| `assignable` | `true` | `true` | **Yes** |
| `type` | `"User Group"` | `"User Group"` | **Yes** |

### Group Assignments

| IG view-name | Stock JSON Key | Our JSON Key | Match? |
|---|---|---|---|
| `permissionId` | `GROUP:GROUPNAME` | `GROUP:GROUPNAME` | **Yes** |
| `holderLink` | BNAME value | BNAME value | **Yes** |
| `revocable` | boolean | boolean | **Yes** |

---

## Summary

| Collection Type | Fully Aligned? | Notes |
|---|---|---|
| **Account** | **No** | 5 key name differences, 1 value difference (description content) |
| **Permission (Roles)** | **Yes** | All fields match including ROLE: prefix |
| **Permission Assignments** | **Yes** | All fields match including date format |
| **Role Hierarchy** | **Yes** | Both parent and child prefixed correctly |
| **TCode** | **Yes** | TCODE: prefix matches |
| **TCode Hierarchy** | **Yes** | ROLE: parent, TCODE: child |
| **Profiles** | **Yes** | No prefix, matches stock |
| **User Groups** | **Yes** | GROUP: prefix matches |
| **Group Assignments** | **Yes** | All fields match |

### Interchangeability

- **Permission template**: Our collector can be used with the stock SAP UM permission template (field names match)
- **Account template**: Our collector **cannot** be used with the stock SAP UM account template (field names differ). Each collector requires its own paired account template.

### To Achieve Full Account Interchangeability

The following changes would be needed in `BapiUserReader.getUserDetail()`:
1. Output `USERNAME:BAPIBNAME` instead of `USERNAME`
2. Output `ADDRESS:FULLNAME` instead of `FULLNAME`
3. Output `ISLOCKED` instead of `LOCKED`, with lowercase `"true"`/`"false"`
4. Output `description` as user type label (from `getAcctDescr(USTYP)`) instead of job function
5. Remove or rename other structure-prefixed keys to match `STRUCTURE:FIELD` format
