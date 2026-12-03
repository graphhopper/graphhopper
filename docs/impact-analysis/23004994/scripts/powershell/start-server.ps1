# Starts GraphHopper on the Andorra map (car profile only). Run this in its OWN PowerShell window and leave it open.
# Needs: JDK 25 + Maven, and the project built once with:
#   mvn -DskipTests "-Dcheckstyle.skip" install -pl web -am
. "$PSScriptRoot\common.ps1"
$jar = Get-ChildItem web\target\graphhopper-web-*-SNAPSHOT.jar | Where-Object { $_.Name -notlike 'original-*' } | Select-Object -First 1
java -Xmx2g "-Ddw.graphhopper.datareader.file=core/files/andorra.osm.pbf" "-Ddw.graphhopper.graph.location=andorra-gh" `
     -jar $jar.FullName server docs/impact-analysis/23004994/scripts/powershell/config-andorra-car.yml 2>&1 | Tee-Object -FilePath graphhopper.log
