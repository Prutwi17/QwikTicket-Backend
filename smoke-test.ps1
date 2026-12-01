$ErrorActionPreference = "Stop"
$base = "http://localhost:8080"
$h = @{ "Content-Type" = "application/json" }

function Show($label, $obj) {
  Write-Output ""
  Write-Output "=== $label ==="
  $obj | ConvertTo-Json -Depth 8
}

# 1. login
$login = Invoke-RestMethod -Method Post -Uri "$base/api/auth/login" -Headers $h `
  -Body '{"email":"user@qwikticket.dev","password":"user1234"}'
Show "LOGIN" @{ user = $login.user; expiresIn = $login.expiresIn }
$auth = @{ Authorization = "Bearer $($login.accessToken)"; "Content-Type" = "application/json" }

# 2. catalogue
$movies = Invoke-RestMethod -Uri "$base/api/movies"
Show "MOVIES" ($movies | Select-Object id, title, durationMinutes, certificate, rating, phase)

$movieId = $movies[0].id
$shows = Invoke-RestMethod -Uri "$base/api/movies/$movieId/shows"
Show "SHOWS for movie $movieId" ($shows | Select-Object id, movieTitle, theatreName, screenName, startTime, basePrice, totalSeats, availableSeats)

# Only a show that has not started yet can be locked/booked.
$future = $shows | Where-Object { [datetime]$_.startTime -gt (Get-Date) } | Select-Object -First 1
if (-not $future) { throw "No upcoming show available to smoke-test." }
$showId = $future.id
Write-Output ""
Write-Output "Using show $showId at $($future.startTime)"

# 3. seat map
$map = Invoke-RestMethod -Uri "$base/api/shows/$showId/seats"
Show "SEAT MAP" @{
  showId = $map.showId; theatre = $map.theatreName; screen = $map.screenName
  rows = $map.rows.Count; total = $map.totalSeats; available = $map.availableSeats
  locked = $map.lockedSeats; booked = $map.bookedSeats
  minPrice = $map.minPrice; maxPrice = $map.maxPrice
  firstRow = ($map.rows[0].seats | Select-Object -First 3 label, seatType, price, status)
}

# 4. pick two free seats
$free = @()
foreach ($row in $map.rows) { foreach ($s in $row.seats) { if ($s.status -eq "AVAILABLE") { $free += $s } } }
$pick = $free[0..1] | ForEach-Object { $_.seatId }
Write-Output ""
Write-Output "Picking seatIds: $($pick -join ', ')  labels: $((($free[0..1] | ForEach-Object { $_.label }) -join ', '))"

# 5. lock
$lockBody = @{ showId = $showId; seatIds = $pick } | ConvertTo-Json
$lock = Invoke-RestMethod -Method Post -Uri "$base/api/locks" -Headers $h -Body $lockBody
Show "LOCK" @{ lockToken = $lock.lockToken; secondsRemaining = $lock.secondsRemaining; held = ($lock.seats | ForEach-Object { $_.label }); rejected = $lock.rejected }

# 6. quote
$quoteBody = @{ showId = $showId; seatIds = $pick } | ConvertTo-Json
$quote = Invoke-RestMethod -Method Post -Uri "$base/api/pricing/quote" -Headers $h -Body $quoteBody
Show "QUOTE" $quote

# 7. booking (idempotency key)
$key = [guid]::NewGuid().ToString()
$bookBody = @{ showId = $showId; seatIds = $pick; lockToken = $lock.lockToken } | ConvertTo-Json
$bkHeaders = @{ Authorization = "Bearer $($login.accessToken)"; "Content-Type" = "application/json"; "Idempotency-Key" = $key }
$booking = Invoke-RestMethod -Method Post -Uri "$base/api/bookings" -Headers $bkHeaders -Body $bookBody
Show "BOOKING" $booking

# 7b. replay the same request -> must return the SAME booking
$booking2 = Invoke-RestMethod -Method Post -Uri "$base/api/bookings" -Headers $bkHeaders -Body $bookBody
Write-Output "Idempotent replay: same ref = $($booking2.bookingRef -eq $booking.bookingRef) ($($booking2.bookingRef))"

# 8. pay
$payBody = @{ method = "UPI"; outcome = "SUCCESS" } | ConvertTo-Json
$paid = Invoke-RestMethod -Method Post -Uri "$base/api/bookings/$($booking.bookingRef)/pay" -Headers $auth -Body $payBody
Show "PAID" @{ ref = $paid.bookingRef; status = $paid.status; confirmedAt = $paid.confirmedAt
  seats = ($paid.seats | ForEach-Object { $_.label }); total = $paid.totalAmount
  tickets = ($paid.tickets | ForEach-Object { $_.ticketCode }); qrPresent = ($paid.tickets[0].qrDataUrl -ne $null) }

# 9. seat map now shows BOOKED
$map2 = Invoke-RestMethod -Uri "$base/api/shows/$showId/seats"
$states = @{}
foreach ($row in $map2.rows) { foreach ($s in $row.seats) { $states[$s.status] = 1 + [int]$states[$s.status] } }
Show "SEAT MAP AFTER PAYMENT" $states

# 10. cancel quote + cancel
$cq = Invoke-RestMethod -Uri "$base/api/bookings/$($booking.bookingRef)/cancellation-quote" -Headers $auth
Show "CANCELLATION QUOTE" $cq

$cancel = Invoke-RestMethod -Method Post -Uri "$base/api/bookings/$($booking.bookingRef)/cancel" -Headers $auth `
  -Body '{"reason":"Changed my plans"}'
Show "CANCELLED" @{ status = $cancel.booking.status; refund = $cancel.refund; message = $cancel.message }

# 11. seat free again
$map3 = Invoke-RestMethod -Uri "$base/api/shows/$showId/seats"
Show "SEAT MAP AFTER CANCEL" (@{ available = $map3.availableSeats; booked = $map3.bookedSeats })

Write-Output ""
Write-Output "SMOKE TEST COMPLETE"
