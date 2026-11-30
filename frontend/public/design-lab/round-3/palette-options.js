/* Proposal previews only. The default page keeps the current teal palette. */
window.NEIGHBOR_PALETTES=[
 {id:'blue',name:'네이비 · 블루',mood:'정확하고 신뢰감 있는 공공 정보 서비스',bg:'#f6f8fb',panel:'#ffffff',ink:'#202d40',secondary:'#485b72',muted:'#607188',line:'#dde4ed',accent:'#265dab',soft:'#e8eff9',canvas:'#edf2f8',land:'#d9e1eb',map:'#9aafcb',selected:'#265dab',strong:'#1c447c'},
 {id:'teal',name:'슬레이트 · 청록',mood:'차분한 지도와 오래 읽기 편한 기록 화면',bg:'#f5f8f8',panel:'#ffffff',ink:'#233438',secondary:'#475f64',muted:'#5e7379',line:'#dce5e6',accent:'#176e63',soft:'#e7f0ee',canvas:'#edf3f3',land:'#d9e3e3',map:'#91b9b2',selected:'#267f72',strong:'#18594f'},
 {id:'forest',name:'오프화이트 · 포레스트',mood:'부드럽고 친근한 생활 안전 게시판',bg:'#f8f9f5',panel:'#ffffff',ink:'#2c352b',secondary:'#53604e',muted:'#687361',line:'#dfe5d9',accent:'#426a37',soft:'#eaf0e3',canvas:'#f0f3ea',land:'#dfe5d6',map:'#a8bd92',selected:'#5a7d42',strong:'#36572c'},
 {id:'orange',name:'잉크 · 오렌지',mood:'절제된 화면에 지역 선택이 또렷한 조합',bg:'#f7f8fa',panel:'#ffffff',ink:'#252c36',secondary:'#515d6d',muted:'#687486',line:'#e0e5ec',accent:'#b35423',soft:'#fbede4',canvas:'#f0f2f5',land:'#dfe3e9',map:'#e2b291',selected:'#b9602c',strong:'#88401e'}
];
const paletteId=new URLSearchParams(location.search).get('palette');
const chosenPalette=window.NEIGHBOR_PALETTES.find(p=>p.id===paletteId);
if(chosenPalette){document.body.dataset.palette=chosenPalette.id;Object.entries(chosenPalette).filter(([key])=>!['id','name','mood'].includes(key)).forEach(([key,value])=>document.body.style.setProperty('--proposal-'+key,value));}
