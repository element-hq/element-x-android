#!/usr/bin/env bash

# Copyright (c) 2026 Element Creations Ltd.
#
# SPDX-License-Identifier: AGPL-3.0-only OR LicenseRef-Element-Commercial.
# Please see LICENSE files in the repository root for full details.

# Publish an application (for instance Element X or Element Pro) on the open testing track or on the production track
# of Google Play, using the Google Play Developer API.
# This script is called by releaseV2.sh, but it can also be run manually, for instance to resume a release.
#
# Usage, <packageName> being the applicationId of the application on Google Play (for instance io.element.android.x),
# and <track> being "beta" (the open testing track) or "production":
#   gplay_release.sh check <packageName> <track>
#       Check that the credentials are working, print the current releases on the track, and check that the
#       service account is allowed to release on the track. Nothing is modified on Google Play.
#   gplay_release.sh upload <packageName> <track> <version> <versionCode> <signedAabPath> <releaseNotesFile>
#       Upload the signed app bundle, and create the release on the track, with the given release notes.
#       A confirmation is asked before committing the change.
#       Exit code: 0 if the release has been committed and sent for review, 2 if it has been committed but NOT sent
#       for review (it has to be sent for review from the Play Console), 1 if it has not been committed.
#   gplay_release.sh download-universal-apk <packageName> <versionCode> <outputApkPath>
#       Download the universal APK generated and signed by Google Play for the given version code.
#
# Requirements: curl, jq and openssl, and the environment variable ELEMENT_X_GPLAY_SERVICE_ACCOUNT_PATH set to
# the path of the JSON key of a Google Cloud service account allowed to publish the application. To set it up:
#   - in a Google Cloud project, enable the "Google Play Android Developer API";
#   - create a service account in this project, and create a JSON key for it;
#   - in the Play Console, go to "Users and permissions" and invite the email of the service account, granting
#     access to the applications to publish only (not to the whole account), with the permission
#     "Release to testing tracks". To publish on the production track, the permission "Release to production, exclude
#     devices, and use Play App Signing" is also required.

releaseNotesLanguage="en-US"
# Exit code of the upload command when the release has been committed, but not sent for review.
exitCodeNotSentForReview=2
# The access token is valid for 1 hour. Renew it after this duration, in seconds, to keep a safety margin.
accessTokenRenewalDelay=3000

fail() {
  printf "Fatal: %s\n" "$1" >&2
  exit 1
}

usage() {
  cat >&2 << EOF
Usage:
  $0 check <packageName> <track>
  $0 upload <packageName> <track> <version> <versionCode> <signedAabPath> <releaseNotesFile>
  $0 download-universal-apk <packageName> <versionCode> <outputApkPath>
<packageName> is the applicationId of the application on Google Play, for instance io.element.android.x.
<track> is "beta" (the open testing track) or "production".
See the header of $0 for more details.
EOF
  exit 1
}

# Set the application to work on. There is no default value, to never publish to the wrong application by mistake.
setPackageName() {
  packageName="$1"
  [[ -n "${packageName}" ]] || usage
  # The package name is used in the URLs, so make sure that it is a valid applicationId.
  if [[ ! "${packageName}" =~ ^[a-zA-Z][a-zA-Z0-9_]*(\.[a-zA-Z][a-zA-Z0-9_]*)+$ ]]; then
    fail "${packageName} is not a valid package name."
  fi
  apiBaseUrl="https://androidpublisher.googleapis.com/androidpublisher/v3/applications/${packageName}"
  uploadBaseUrl="https://androidpublisher.googleapis.com/upload/androidpublisher/v3/applications/${packageName}"
}

# Set the track to publish on. There is no default value, to never publish to production by mistake.
setTrack() {
  track="$1"
  case "${track}" in
    # "beta" is the name of the open testing track in the API.
    beta) trackLabel="open testing" ;;
    production) trackLabel="production" ;;
    *) usage ;;
  esac
}

# Encode the standard input to base64url, without padding.
base64Url() {
  openssl base64 -A | tr '+/' '-_' | tr -d '='
}

# Get an OAuth access token for the service account, using a JWT signed with its private key.
# See https://developers.google.com/identity/protocols/oauth2/service-account#httprest
authenticate() {
  local keyFile="${ELEMENT_X_GPLAY_SERVICE_ACCOUNT_PATH}"
  [[ -n "${keyFile}" ]] || fail "ELEMENT_X_GPLAY_SERVICE_ACCOUNT_PATH is not defined in the environment."
  [[ -f "${keyFile}" ]] || fail "the file ${keyFile} (ELEMENT_X_GPLAY_SERVICE_ACCOUNT_PATH) does not exist."
  for tool in curl jq openssl; do
    command -v "${tool}" &> /dev/null || fail "${tool} is not installed."
  done

  local clientEmail tokenUri now header claims unsignedJwt signature response
  clientEmail=$(jq -r '.client_email // empty' "${keyFile}")
  tokenUri=$(jq -r '.token_uri // "https://oauth2.googleapis.com/token"' "${keyFile}")
  [[ -n "${clientEmail}" ]] || fail "the file ${keyFile} is not a service account key."

  now=$(date +%s)
  header=$(printf '{"alg":"RS256","typ":"JWT"}' | base64Url)
  claims=$(jq -cjn \
    --arg iss "${clientEmail}" \
    --arg aud "${tokenUri}" \
    --argjson iat "${now}" \
    '{iss: $iss, scope: "https://www.googleapis.com/auth/androidpublisher", aud: $aud, iat: $iat, exp: ($iat + 3600)}' \
    | base64Url)
  unsignedJwt="${header}.${claims}"
  # The private key is given through a pipe, so that it is never written to the disk.
  signature=$(printf "%s" "${unsignedJwt}" \
    | openssl dgst -sha256 -sign <(jq -r '.private_key' "${keyFile}") \
    | base64Url)
  [[ -n "${signature}" ]] || fail "unable to sign the authentication request with the key ${keyFile}."

  if ! response=$(curl -sS --fail-with-body -X POST "${tokenUri}" \
      --data-urlencode "grant_type=urn:ietf:params:oauth:grant-type:jwt-bearer" \
      --data-urlencode "assertion=${unsignedJwt}.${signature}"); then
    fail "unable to get an access token for ${clientEmail}: ${response}"
  fi
  accessToken=$(printf "%s" "${response}" | jq -r '.access_token // empty')
  [[ -n "${accessToken}" ]] || fail "no access token in the authentication response."
  accessTokenTime="${now}"
  printf "Authenticated on Google Play as %s.\n" "${clientEmail}"
}

# Renew the access token if it is about to expire. The script can wait for user input for a long time, so this must
# be called before any API call following a prompt.
# This must not be called from a subshell (for instance in "$(...)"), else the renewed token would be lost.
renewAccessTokenIfNeeded() {
  if (( $(date +%s) - accessTokenTime > accessTokenRenewalDelay )); then
    authenticate
  fi
}

# Call the API and print the response body. On error, print the error to stderr and return 1.
# Usage: api <method> <url> [extra curl arguments...]
# The access token is given through a pipe, so that it does not appear in the list of processes.
api() {
  local method="$1" url="$2" response
  shift 2
  if ! response=$(curl -sS --fail-with-body -X "${method}" \
      -H @<(printf "Authorization: Bearer %s\n" "${accessToken}") \
      "$@" "${url}"); then
    printf "Error: %s %s failed:\n%s\n" "${method}" "${url%%\?*}" "${response}" >&2
    return 1
  fi
  printf "%s" "${response}"
}

editId=""

# Make sure that an uncommitted edit is discarded when the script exits, including when it is interrupted
# (for instance with Ctrl+C during the upload or at a prompt).
onExit() {
  if [[ -n "${editId}" ]]; then
    printf "\nDiscarding the uncommitted changes on Google Play...\n" >&2
    deleteEdit
  fi
}
trap onExit EXIT
trap 'exit 130' INT
trap 'exit 143' TERM

createEdit() {
  local response
  response=$(api POST "${apiBaseUrl}/edits") || fail "unable to create an edit."
  editId=$(printf "%s" "${response}" | jq -r '.id // empty')
  [[ -n "${editId}" ]] || fail "no edit id in the response."
}

# Delete the current edit, discarding all its changes.
deleteEdit() {
  if [[ -n "${editId}" ]]; then
    renewAccessTokenIfNeeded
    api DELETE "${apiBaseUrl}/edits/${editId}" > /dev/null && printf "The changes have been discarded.\n"
    editId=""
  fi
}

# Commit the current edit, with the given query parameters.
# Print the response body, including the error body in case of failure, and return 1 on error.
# See https://developers.google.com/android-publisher/api-ref/rest/v3/edits/commit
commitEdit() {
  curl -sS --fail-with-body -X POST \
    -H @<(printf "Authorization: Bearer %s\n" "${accessToken}") \
    "${apiBaseUrl}/edits/${editId}:commit?$1"
}

# Discard the current edit and exit with an error.
abortEdit() {
  printf "Fatal: %s\n" "$1" >&2
  deleteEdit
  exit 1
}

check() {
  authenticate
  createEdit
  local response
  response=$(api GET "${apiBaseUrl}/edits/${editId}/tracks/${track}") || abortEdit "unable to read the track ${track}."
  printf "Current releases on the track %s: %s\n" "${track}" \
    "$(printf "%s" "${response}" | jq -c '[.releases[]? | {name, status, versionCodes}]')"

  # Reading a track does not need the permission to release on it, and updating a track in an edit does not need it
  # either: the permission is only checked when the edit is validated or committed. So write the track back unchanged,
  # and validate the edit, which is then deleted without being committed.
  api PUT "${apiBaseUrl}/edits/${editId}/tracks/${track}" \
      -H "Content-Type: application/json" \
      --data "${response}" > /dev/null || abortEdit "unable to update the track ${track}."
  if ! api POST "${apiBaseUrl}/edits/${editId}:validate" > /dev/null; then
    abortEdit "unable to validate a change on the ${trackLabel} track, see the error above. If it is a permission error, check the permissions of the service account in \"Users and permissions\" in the Play Console."
  fi
  printf "The service account is allowed to release on the %s track.\n" "${trackLabel}"
  deleteEdit
}

upload() {
  local version="$1" versionCode="$2" aabPath="$3" releaseNotesFile="$4"
  [[ -n "${releaseNotesFile}" ]] || usage
  [[ -f "${aabPath}" ]] || fail "the file ${aabPath} does not exist."
  [[ -f "${releaseNotesFile}" ]] || fail "the file ${releaseNotesFile} does not exist."

  authenticate
  createEdit

  printf "Uploading %s, this can take a while...\n" "${aabPath}"
  local response uploadedVersionCode
  response=$(api POST "${uploadBaseUrl}/edits/${editId}/bundles?uploadType=media" \
      -H "Content-Type: application/octet-stream" \
      --data-binary @"${aabPath}") || abortEdit "unable to upload the app bundle."
  uploadedVersionCode=$(printf "%s" "${response}" | jq -r '.versionCode // empty')
  if [[ "${uploadedVersionCode}" != "${versionCode}" ]]; then
    abortEdit "the uploaded app bundle has the version code ${uploadedVersionCode}, but ${versionCode} was expected."
  fi
  printf "The app bundle with version code %s has been uploaded.\n" "${uploadedVersionCode}"

  # Updating the track replaces all its releases. The completed release is expected to be superseded by the new one,
  # but the other releases (draft, in progress or halted) would be removed too, so warn about them.
  local currentTrack replacedReleases
  currentTrack=$(api GET "${apiBaseUrl}/edits/${editId}/tracks/${track}") || abortEdit "unable to read the track ${track}."
  replacedReleases=$(printf "%s" "${currentTrack}" | jq -r '.releases[]? | select(.status != "completed")
    | " - \(.name // "unnamed release") (status: \(.status), version codes: \(.versionCodes // [] | join(", ")))"')

  printf "Creating the release on the track %s...\n" "${track}"
  # The release name follows the format used by the Play Console: "versionCode (versionName)".
  local trackBody
  trackBody=$(jq -n \
    --arg track "${track}" \
    --arg name "${versionCode} (${version})" \
    --arg versionCode "${versionCode}" \
    --arg language "${releaseNotesLanguage}" \
    --rawfile notes "${releaseNotesFile}" \
    '{track: $track, releases: [{name: $name, versionCodes: [$versionCode], status: "completed", releaseNotes: [{language: $language, text: ($notes | rtrimstr("\n"))}]}]}')
  api PUT "${apiBaseUrl}/edits/${editId}/tracks/${track}" \
      -H "Content-Type: application/json" \
      --data "${trackBody}" > /dev/null || abortEdit "unable to update the track ${track}."

  api POST "${apiBaseUrl}/edits/${editId}:validate" > /dev/null || abortEdit "the changes are not valid."

  printf "\nThe release is ready:\n"
  printf " - application: %s\n" "${packageName}"
  printf " - track: %s (%s)\n" "${track}" "${trackLabel}"
  printf " - version: %s (%s)\n" "${version}" "${versionCode}"
  printf " - release notes (%s):\n%s\n\n" "${releaseNotesLanguage}" "$(cat "${releaseNotesFile}")"
  local defaultCommit="yes"
  if [[ -n "${replacedReleases}" ]]; then
    printf "WARNING: the following releases on the track %s will be REMOVED by this release:\n%s\n\n" "${track}" "${replacedReleases}"
    defaultCommit="no"
  fi
  read -r -p "Commit the release to the ${trackLabel} track (yes/no) default to ${defaultCommit}? " doCommit
  doCommit=${doCommit:-${defaultCommit}}
  if [ "${doCommit}" != "yes" ]; then
    abortEdit "the release has not been committed."
  fi

  # Committing the edit also sends the changes for review by Google, even when managed publishing is enabled.
  # Managed publishing only holds back the publication of the approved changes, which has to be done from the
  # Play Console (there is no API for that).
  # By default, the API would cancel any review in progress for the app and send everything for review again, which
  # can push the app to the back of the review queue. So ask for confirmation before doing that.
  local commitResponse sentForReview=1
  renewAccessTokenIfNeeded
  if ! commitResponse=$(commitEdit "changesInReviewBehavior=ERROR_IF_IN_REVIEW"); then
    if grep -q "CHANGES_ALREADY_IN_REVIEW" <<< "${commitResponse}"; then
      printf "\nThere are already changes in review for this application on Google Play.\n"
      read -r -p "Cancel that review, and send all the changes for review again (yes/no) default to no? " doCancelReview
      doCancelReview=${doCancelReview:-no}
      if [ "${doCancelReview}" != "yes" ]; then
        abortEdit "the release has not been committed, because there are changes in review."
      fi
      renewAccessTokenIfNeeded
      commitResponse=$(commitEdit "changesInReviewBehavior=CANCEL_IN_REVIEW_AND_SUBMIT") \
        || abortEdit "unable to commit the release: ${commitResponse}"
    elif grep -q "changesNotSentForReview" <<< "${commitResponse}"; then
      # This happens for instance after a rejection: the changes have to be sent for review from the Play Console.
      printf "\nGoogle Play cannot send the changes for review automatically:\n%s\n" "${commitResponse}"
      read -r -p "Commit the release without sending it for review? You will have to send it for review from the Play Console (yes/no) default to yes? " doCommitNotSent
      doCommitNotSent=${doCommitNotSent:-yes}
      if [ "${doCommitNotSent}" != "yes" ]; then
        abortEdit "the release has not been committed."
      fi
      renewAccessTokenIfNeeded
      commitResponse=$(commitEdit "changesNotSentForReview=true") \
        || abortEdit "unable to commit the release: ${commitResponse}"
      sentForReview=0
    else
      abortEdit "unable to commit the release: ${commitResponse}"
    fi
  fi
  editId=""
  if [[ ${sentForReview} -eq 1 ]]; then
    printf "The release %s has been created on the %s track, and sent for review by Google.\n" "${version}" "${trackLabel}"
  else
    printf "The release %s has been created on the %s track, but it has NOT been sent for review. Send it for review from \"Publishing overview\" in the Play Console.\n" "${version}" "${trackLabel}"
    exit "${exitCodeNotSentForReview}"
  fi
}

downloadUniversalApk() {
  local versionCode="$1" outputApkPath="$2"
  [[ -n "${outputApkPath}" ]] || usage

  authenticate

  # The APKs are generated by Google Play after the upload of the app bundle, so they can take a few minutes to be available.
  local downloadId="" response
  printf "Looking for the universal APK of version code %s...\n" "${versionCode}"
  for _ in $(seq 1 30); do
    if response=$(api GET "${apiBaseUrl}/generatedApks/${versionCode}" 2> /dev/null); then
      downloadId=$(printf "%s" "${response}" | jq -r '.generatedApks[0].generatedUniversalApk.downloadId // empty')
      if [[ -n "${downloadId}" ]]; then
        break
      fi
    fi
    printf "The universal APK is not available yet, waiting...\n"
    sleep 20
  done
  [[ -n "${downloadId}" ]] || fail "the universal APK of version code ${versionCode} is not available."

  printf "Downloading the universal APK to %s...\n" "${outputApkPath}"
  mkdir -p "$(dirname "${outputApkPath}")"
  local encodedDownloadId partialPath="${outputApkPath}.part"
  encodedDownloadId=$(jq -rn --arg id "${downloadId}" '$id | @uri')
  if ! curl -sS --fail-with-body \
      -H @<(printf "Authorization: Bearer %s\n" "${accessToken}") \
      -o "${partialPath}" \
      "${apiBaseUrl}/generatedApks/${versionCode}/downloads/${encodedDownloadId}:download?alt=media"; then
    printf "Error: the download has failed:\n%s\n" "$(cat "${partialPath}" 2> /dev/null)" >&2
    rm -f "${partialPath}"
    exit 1
  fi
  mv "${partialPath}" "${outputApkPath}"
  printf "The universal APK has been downloaded to %s.\n" "${outputApkPath}"
}

case "$1" in
  check)
    setPackageName "$2"
    setTrack "$3"
    check
    ;;
  upload)
    setPackageName "$2"
    setTrack "$3"
    upload "$4" "$5" "$6" "$7"
    ;;
  download-universal-apk)
    setPackageName "$2"
    downloadUniversalApk "$3" "$4"
    ;;
  *)
    usage
    ;;
esac
