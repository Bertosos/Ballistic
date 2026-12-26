export OMP_NUM_THREADS=1
HIER=$(cd "$(dirname "$0")" && pwd)
cd $BALLISTIC_DATEN/dev
for v in "halle5 h5" "halle9 h9" "hart d1" "ntrp ntrp" "sand17 lk"; do set -- $v
 for p in 0 1 2 3; do python3 $HIER/haltung_pc.py $1.json $BALLISTIC_DATEN/daten/$2/v.mp4 p_$1 $p 4 2>/dev/null & done; wait
done
