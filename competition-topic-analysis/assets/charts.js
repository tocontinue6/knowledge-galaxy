(function () {
  var style = getComputedStyle(document.documentElement);
  var accent = style.getPropertyValue('--accent').trim();
  var accent2 = style.getPropertyValue('--accent2').trim();
  var ink = style.getPropertyValue('--ink').trim();
  var muted = style.getPropertyValue('--muted').trim();
  var rule = style.getPropertyValue('--rule').trim();

  var el = document.getElementById('chart-radar');
  if (!el) return;

  var chart = echarts.init(el, null, { renderer: 'svg' });

  chart.setOption({
    animation: false,
    color: [accent, accent2, ink, muted],
    tooltip: { trigger: 'item', appendToBody: true },
    legend: {
      bottom: 6,
      itemWidth: 14,
      itemHeight: 3,
      itemGap: 20,
      textStyle: { color: muted, fontSize: 12 }
    },
    radar: {
      center: ['50%', '45%'],
      radius: '58%',
      indicator: [
        { name: '内容厚度', max: 5 },
        { name: '用户反馈', max: 5 },
        { name: '底座复用', max: 5 },
        { name: '2 人可维护', max: 5 },
        { name: '赛制覆盖', max: 5 }
      ],
      axisName: { color: ink, fontSize: 12 },
      splitNumber: 5,
      splitLine: { lineStyle: { color: rule } },
      splitArea: { areaStyle: { color: ['rgba(44,74,124,0.025)', 'rgba(255,255,255,0)'] } },
      axisLine: { lineStyle: { color: rule } }
    },
    series: [{
      type: 'radar',
      symbolSize: 5,
      lineStyle: { width: 2 },
      areaStyle: { opacity: 0.05 },
      data: [
        { value: [5, 5, 5, 4, 4], name: 'A 科研知识基础设施' },
        { value: [5, 3, 5, 4, 3], name: 'B 古建筑数字文化' },
        { value: [3, 5, 3, 5, 4], name: 'C 校园科研协作' },
        { value: [4, 3, 4, 4, 3], name: 'D 无障碍与适老化' }
      ]
    }]
  });

  window.addEventListener('resize', function () { chart.resize(); });
})();
