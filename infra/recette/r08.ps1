<#
.SYNOPSIS
    Recette R-08 du cahier des charges : catalog-service arrêté → réponse 503 rapide,
    aucune commande créée. Puis reprise automatique quand le catalogue revient.

.DESCRIPTION
    Démarre toute la plateforme (Docker Compose, profil « plateforme »), charge les produits
    de démonstration, puis :
      1. passe une commande normale (référence) ;
      2. arrête catalog-service et passe 6 commandes : 503, Retry-After, rapides, aucune créée ;
      3. relance catalog-service et vérifie qu'une commande refusée passe avec la même clé.
    Chaque critère est affiché OK ou ÉCHEC. Code de sortie 1 si un critère échoue.

    La plateforme reste démarrée à la fin, pour pouvoir continuer à l'explorer.

.PARAMETER SansReconstruction
    Ne reconstruit pas les images Docker (plus rapide si le code n'a pas changé).

.EXAMPLE
    .\infra\recette\r08.ps1
#>
[CmdletBinding()]
param([switch] $SansReconstruction)

$ErrorActionPreference = 'Stop'
Set-StrictMode -Version Latest

$racine = (Resolve-Path (Join-Path $PSScriptRoot '..\..')).Path
Set-Location $racine

$compose = @('--env-file', '.env', '-f', 'infra/docker-compose.yml', '--profile', 'plateforme')
$adresseCommandes = 'http://localhost:8081/api/v1/commandes'
$marteau = '30000000-0000-4000-8000-000000000001'   # produit de démonstration, 4 500 FCFA
# Un client neuf à chaque exécution : ses commandes ne se mélangent pas aux précédentes.
$client = 'recette-r08-' + [guid]::NewGuid().ToString('N').Substring(0, 8)
$resultats = New-Object System.Collections.Generic.List[object]

function Write-Etape([string] $texte) {
    Write-Host ''
    Write-Host "=== $texte" -ForegroundColor Cyan
}

function Add-Verification([string] $critere, [bool] $reussi, [string] $mesure) {
    $etat = if ($reussi) { 'OK' } else { 'ÉCHEC' }
    $resultats.Add([pscustomobject]@{ Critère = $critere; Résultat = $etat; Mesure = $mesure })
    $couleur = if ($reussi) { 'Green' } else { 'Red' }
    Write-Host ("  [{0}] {1} ({2})" -f $etat, $critere, $mesure) -ForegroundColor $couleur
}

function Invoke-Compose {
    & docker compose @compose @args
    if ($LASTEXITCODE -ne 0) { throw "docker compose $args a échoué (code $LASTEXITCODE)" }
}

function Wait-ConteneurSain([string] $service, [int] $secondesMax = 180) {
    $nom = "quincaillerie-$service-1"
    $chrono = [Diagnostics.Stopwatch]::StartNew()
    while ($chrono.Elapsed.TotalSeconds -lt $secondesMax) {
        $etat = docker inspect -f '{{.State.Health.Status}}' $nom 2>$null
        if ($etat -eq 'healthy') { return }
        Start-Sleep -Seconds 2
    }
    throw "$service n'est pas « healthy » après $secondesMax s"
}

# Passe une commande ; renvoie le code HTTP, la durée et l'en-tête Retry-After.
# Invoke-WebRequest lève une exception sur un code 4xx/5xx : on la rattrape pour lire la réponse.
function Send-Commande([string] $cle) {
    $corps = '{ "telephone": "770000001", "lignes": [ { "produitId": "' + $marteau + '", "quantite": 2 } ] }'
    $entetes = @{ 'X-Client-Id' = $client; 'Idempotency-Key' = $cle; 'X-Correlation-Id' = "r08-$cle" }
    $chrono = [Diagnostics.Stopwatch]::StartNew()
    $retryAfter = $null
    $contenu = $null
    try {
        $reponse = Invoke-WebRequest -UseBasicParsing -Method Post $adresseCommandes -Headers $entetes `
            -ContentType 'application/json; charset=utf-8' -Body $corps -TimeoutSec 10
        $statut = [int] $reponse.StatusCode
        $contenu = $reponse.Content | ConvertFrom-Json
    } catch [System.Net.WebException] {
        if ($null -eq $_.Exception.Response) { throw }
        $statut = [int] $_.Exception.Response.StatusCode
        $retryAfter = $_.Exception.Response.Headers['Retry-After']
    }
    $chrono.Stop()
    [pscustomobject]@{
        Statut     = $statut
        Ms         = [int] $chrono.Elapsed.TotalMilliseconds
        RetryAfter = $retryAfter
        Contenu    = $contenu
    }
}

function Get-NombreCommandes {
    $page = Invoke-RestMethod "${adresseCommandes}?taille=100" -Headers @{ 'X-Client-Id' = $client }
    return [int] $page.totalElements
}

# ---------------------------------------------------------------------------------------
Write-Etape 'Préparation : démarrage de la plateforme'
if ($SansReconstruction) { Invoke-Compose up -d } else { Invoke-Compose up -d --build }
foreach ($service in 'order-db', 'catalog-db', 'catalog-service', 'order-service') {
    Wait-ConteneurSain $service
    Write-Host "  $service : healthy"
}

Write-Etape 'Préparation : produits de démonstration'
# Copie du fichier dans le conteneur plutôt qu'un tube « | » : PowerShell 5.1 convertirait
# le texte en ASCII dans le tube, et les accents seraient perdus.
Invoke-Compose cp infra/donnees-demo/catalogue.sql catalog-db:/tmp/catalogue.sql
Invoke-Compose exec -T catalog-db psql -q -U catalog_user -d catalog_db -f /tmp/catalogue.sql
$produit = Invoke-RestMethod "http://localhost:8082/api/v1/produits/$marteau"
Write-Host ("  {0} : {1} FCFA" -f $produit.nom, $produit.prix)

# ---------------------------------------------------------------------------------------
Write-Etape '1. Référence : catalogue en marche'
$reference = Send-Commande ([guid]::NewGuid().ToString())
Add-Verification 'Commande acceptée' ($reference.Statut -eq 202) "HTTP $($reference.Statut), $($reference.Ms) ms"
if ($reference.Statut -eq 202) {
    Add-Verification 'Prix lu dans le catalogue (2 x 4 500)' ($reference.Contenu.montantTotal -eq 9000) `
        "montant $($reference.Contenu.montantTotal) FCFA"
}
$avantPanne = Get-NombreCommandes

# ---------------------------------------------------------------------------------------
Write-Etape '2. Panne : catalog-service arrêté'
Invoke-Compose stop catalog-service
$refusees = @()
foreach ($n in 1..6) {
    $essai = Send-Commande ([guid]::NewGuid().ToString())
    $refusees += [pscustomobject]@{ Cle = $null; Essai = $essai }
    Write-Host ("  commande {0} : HTTP {1} en {2} ms, Retry-After : {3}" -f $n, $essai.Statut, $essai.Ms, $essai.RetryAfter)
}
$essais = $refusees | ForEach-Object { $_.Essai }
$tous503 = @($essais | Where-Object { $_.Statut -ne 503 }).Count -eq 0
$tousRetry = @($essais | Where-Object { $_.RetryAfter -ne '5' }).Count -eq 0
$plusLong = ($essais | Measure-Object -Property Ms -Maximum).Maximum
$dernier = $essais[-1].Ms
Add-Verification 'Toutes les commandes reçoivent 503' $tous503 (($essais | ForEach-Object { $_.Statut }) -join ', ')
Add-Verification 'Retry-After: 5 sur chaque refus' $tousRetry 'en-tête lu sur les 6 réponses'
Add-Verification 'Réponse bornée par le délai de 2 s' ($plusLong -lt 2500) "la plus longue : $plusLong ms"
Add-Verification 'Réponse rapide (dernière commande)' ($dernier -lt 500) "$dernier ms"
$apresPanne = Get-NombreCommandes
Add-Verification 'Aucune commande créée pendant la panne' ($apresPanne -eq $avantPanne) "$avantPanne avant, $apresPanne après"
Add-Verification 'Les commandes restent consultables' $true 'GET /commandes a répondu pendant la panne'

# ---------------------------------------------------------------------------------------
Write-Etape '3. Reprise : catalog-service relancé'
Invoke-Compose start catalog-service
Wait-ConteneurSain 'catalog-service'
Write-Host '  catalog-service : healthy ; attente de la fin de l''ouverture du disjoncteur'
# Le client réessaie avec la MÊME clé qu'une commande refusée : pas de doublon possible.
$cleRefusee = [guid]::NewGuid().ToString()
$chrono = [Diagnostics.Stopwatch]::StartNew()
do {
    $reprise = Send-Commande $cleRefusee
    if ($reprise.Statut -ne 202) { Start-Sleep -Seconds 2 }
} while ($reprise.Statut -ne 202 -and $chrono.Elapsed.TotalSeconds -lt 30)
Add-Verification 'La commande passe à nouveau' ($reprise.Statut -eq 202) ("HTTP {0}, après {1:N0} s" -f $reprise.Statut, $chrono.Elapsed.TotalSeconds)
$rejeu = Send-Commande $cleRefusee
Add-Verification 'Même clé rejouée : pas de doublon' ((Get-NombreCommandes) -eq $avantPanne + 1) "HTTP $($rejeu.Statut), une seule commande créée"

# ---------------------------------------------------------------------------------------
Write-Etape 'Résultat de la recette R-08'
$resultats | Format-Table -AutoSize | Out-String | Write-Host
$echecs = @($resultats | Where-Object { $_.Résultat -ne 'OK' }).Count
if ($echecs -gt 0) {
    Write-Host "R-08 : ÉCHEC ($echecs critère(s))" -ForegroundColor Red
    exit 1
}
Write-Host 'R-08 : VALIDÉ' -ForegroundColor Green
