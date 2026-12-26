export JAVA_OPTS="-Xmx3g" OMP_NUM_THREADS=1
T=$(cd "$(dirname "$0")/.." && pwd); R=$T/kernlauf/build/install/lauf/bin/lauf; X=$BALLISTIC_DATEN/daten/paket/x; N=$BALLISTIC_DATEN/neu
eins(){ [ -n "$OHNE" ] || { $R $X/$2.txt $N/$1.json >/dev/null 2>&1; python3 $T/haltung.py $N/$1.json $BALLISTIC_DATEN/daten/$3/v.mp4 $BALLISTIC_DATEN/modell/gelenke.tflite --out $N/$1.haltung --teile $5 2>/dev/null >$N/$1.log; }
 $R $X/$2.txt $N/$1.json $N/$1.haltung >/dev/null 2>&1; { echo "== $1 $(cat $N/$1.log)"; python3 $T/haltung.py $N/$1.json --truth $T/pruefdaten/$4_schlagart.json; } > $N/$1.erg; }
if [ -n "$OHNE" ]; then for v in "halle5 halle_5min h5 halle_5min" "hart hartplatz d1 hartplatz_7min" "halle9 halle_9min h9 halle_9min" "ntrp halle_21min_ntrp ntrp halle_21min" "sand17 sand_17min lk sand_17min"; do eins $v 1 & done; wait
else for v in "halle5 halle_5min h5 halle_5min" "hart hartplatz d1 hartplatz_7min" "halle9 halle_9min h9 halle_9min" "ntrp halle_21min_ntrp ntrp halle_21min" "sand17 sand_17min lk sand_17min"; do eins $v 4; done; fi
cat $N/{sand17,halle5,halle9,ntrp,hart}.erg
